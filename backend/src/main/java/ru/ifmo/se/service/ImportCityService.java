package ru.ifmo.se.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedExecutorService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import ru.ifmo.se.exception.ImportDataException;
import ru.ifmo.se.exception.ImportSubmissionException;
import ru.ifmo.se.model.ImportCityHistory;

@Named
@ApplicationScoped
public class ImportCityService {
    private static final Logger LOGGER = Logger.getLogger(ImportCityService.class.getName());

    private final Set<Integer> claimedImports = ConcurrentHashMap.newKeySet();

    @Resource(lookup = "java:comp/DefaultManagedExecutorService")
    private ManagedExecutorService executor;
    @Inject
    private ImportHistoryService historyService;
    @Inject
    private ImportCityExecutor importExecutor;
    @Inject
    private ObjectStorageService storage;

    private Runnable importTask(byte[] csv, int historyId) {
        return () -> {
            if (!claimedImports.add(historyId)) {
                return;
            }
            try {
                String objectKey = historyService.findRunningObjectKey(historyId);
                if (objectKey == null) {
                    return;
                }
                var cities = importExecutor.parseCsv(csv);
                uploadFile(csv, objectKey);
                importExecutor.executeImport(cities, historyId);
            } catch (RuntimeException e) {
                markFailed(historyId, e);
            } finally {
                claimedImports.remove(historyId);
            }
        };
    }

    private void uploadFile(byte[] csv, String objectKey) {
        try {
            storage.upload(objectKey, new ByteArrayInputStream(csv), csv.length, "text/csv");
        } catch (RuntimeException e) {
            throw new ImportDataException("Не удалось сохранить CSV в файловом хранилище.", e);
        }
    }

    public ImportCityHistory acceptImport(InputStream in, String fileName, String userLogin) {
        String objectKey = "imports/" + UUID.randomUUID() + ".csv";
        ImportCityHistory history = historyService.createNewImportHistory(fileName, userLogin, objectKey);
        try {
            executor.submit(importTask(in.readAllBytes(), history.getId()));
        } catch (IOException | RejectedExecutionException e) {
            markFailed(history.getId(), e);
            throw new ImportSubmissionException(e);
        }

        return history;
    }

    private void markFailed(int historyId, Exception error) {
        LOGGER.log(Level.WARNING, "При выполнении импорта " + historyId + " возникла ошибка.", error);
        try {
            removeFile(historyId, historyService.markFailed(historyId, failureMessage(error)));
        } catch (RuntimeException historyError) {
            LOGGER.log(Level.WARNING, "Компенсация импорта " + historyId + " будет повторена.", historyError);
        }
    }

    public void retryPendingCleanups() {
        for (int historyId : historyService.findPendingCleanups()) {
            if (!claimedImports.add(historyId)) {
                continue;
            }
            try {
                removeFile(historyId, historyService.recoverPendingCleanup(historyId));
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Компенсация импорта " + historyId + " будет повторена.", e);
            } finally {
                claimedImports.remove(historyId);
            }
        }
    }

    private void removeFile(int historyId, String objectKey) {
        if (objectKey != null) {
            storage.delete(objectKey);
            historyService.completeCleanup(historyId, objectKey);
        }
    }

    private String failureMessage(Exception error) {
        if (error instanceof IOException) {
            return "Не удалось прочитать загруженный CSV-файл.";
        }
        if (error instanceof RejectedExecutionException) {
            return "Не удалось запустить импорт. Повторите попытку позже.";
        }
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ImportDataException dataError) {
                return dataError.getMessage();
            }
            if (cause instanceof SQLException sqlError) {
                String state = sqlError.getSQLState();
                if (state != null) {
                    return switch (state) {
                        case "23505" ->
                            "Импорт содержит повторяющиеся значения или конфликтует с существующими данными.";
                        case "23503" -> "Связанный объект не найден или был удалён во время импорта.";
                        case "23502" -> "Не заполнено обязательное поле.";
                        case "23514" -> "Значения нарушают ограничения предметной области.";
                        default -> "Не удалось завершить импорт из-за ошибки базы данных.";
                    };
                }
            }
        }
        return "Не удалось завершить импорт из-за внутренней ошибки сервера.";
    }
}
