package ru.ifmo.se.service;

import java.util.List;
import java.util.NoSuchElementException;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import ru.ifmo.se.cache.LogL2Cache;
import ru.ifmo.se.dto.response.ImportCityHistoryDto;
import ru.ifmo.se.dto.response.PageResponse;
import ru.ifmo.se.exception.ImportSubmissionException;
import ru.ifmo.se.model.ImportCityHistory;
import ru.ifmo.se.model.ImportStatus;
import ru.ifmo.se.repository.ImportCityHistoryRepository;

@Named
@ApplicationScoped
public class ImportHistoryService {
    @Inject
    private ImportCityHistoryRepository historyRepository;

    @PersistenceContext(unitName = "city-PU")
    private EntityManager em;

    @LogL2Cache
    @Transactional
    public ImportCityHistory getImportHistoryById(@NotNull @Positive Integer id) {
        ImportCityHistory history = em.find(ImportCityHistory.class, id);
        if (history == null) {
            throw new NoSuchElementException();
        }
        return history;
    }

    @Transactional
    public PageResponse<ImportCityHistoryDto> getImportHistory(int page, int size, String login, boolean admin) {
        PageRequest request = PageRequest.ofPage(page, size, true);
        Order<ImportCityHistory> order = Order.by(Sort.desc("id"));
        Page<ImportCityHistory> history = admin
            ? historyRepository.findAll(request, order)
            : historyRepository.findByUserLogin(login, request, order);

        return PageResponse.<ImportCityHistoryDto>builder()
            .page(page)
            .size(size)
            .hasNext(history.hasNext())
            .totalPages(history.totalPages())
            .totalElements(history.totalElements())
            .content(history.content().stream().map(ImportCityHistoryDto::from).toList())
            .build();
    }

    @Transactional(value = TxType.REQUIRES_NEW)
    public ImportCityHistory createNewImportHistory(String fileName, String userLogin, String objectKey) {
        try {
            ImportCityHistory history = ImportCityHistory.builder()
                .fileName(fileName)
                .objectKey(objectKey)
                .sagaPending(true)
                .userLogin(userLogin)
                .importStatus(ImportStatus.RUNNING)
                .build();
            em.persist(history);
            return history;
        } catch (RuntimeException e) { // db errors
            throw new ImportSubmissionException(e);
        }
    }

    @Transactional(TxType.MANDATORY)
    public ImportCityHistory lockImport(int historyId) {
        return em.find(ImportCityHistory.class, historyId, LockModeType.PESSIMISTIC_WRITE);
    }

    @Transactional
    public String findRunningObjectKey(int historyId) {
        return em.createQuery("""
            SELECT h.objectKey FROM ImportCityHistory h
            WHERE h.id = :id AND h.importStatus = :running AND h.sagaPending = true
            """, String.class)
            .setParameter("id", historyId)
            .setParameter("running", ImportStatus.RUNNING)
            .getSingleResultOrNull();
    }

    @Transactional(TxType.REQUIRES_NEW)
    public String markFailed(int historyId, String errorMsg) {
        return prepareCleanup(lockImport(historyId), errorMsg);
    }

    @Transactional
    public List<Integer> findPendingCleanups() {
        return em.createQuery("""
            SELECT h.id FROM ImportCityHistory h
            WHERE h.sagaPending = true AND (h.importStatus = :failed OR
                (h.importStatus = :running AND h.importDate < local datetime - 20 second))
            ORDER BY h.id
            """, Integer.class)
            .setParameter("failed", ImportStatus.FAILED)
            .setParameter("running", ImportStatus.RUNNING)
            .setMaxResults(20)
            .getResultList();
    }

    @Transactional(TxType.REQUIRES_NEW)
    public String recoverPendingCleanup(int historyId) {
        List<ImportCityHistory> locked = em.createQuery(
            "SELECT h FROM ImportCityHistory h WHERE h.id = :id AND h.sagaPending = true",
            ImportCityHistory.class)
            .setParameter("id", historyId)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .setHint("jakarta.persistence.lock.timeout", -2)
            .getResultList();
        return prepareCleanup(locked.isEmpty() ? null : locked.getFirst(), "Импорт был прерван.");
    }

    @Transactional(TxType.REQUIRES_NEW)
    public void completeCleanup(int historyId, String objectKey) {
        ImportCityHistory history = lockImport(historyId);
        if (history != null && history.getImportStatus() == ImportStatus.FAILED
            && objectKey.equals(history.getObjectKey())) {
            history.setObjectKey(null);
            history.setSagaPending(false);
        }
    }

    private String prepareCleanup(ImportCityHistory history, String errorMsg) {
        if (history == null || !history.isSagaPending() || history.getImportStatus() == ImportStatus.SUCCESS) {
            return null;
        }
        if (history.getImportStatus() == ImportStatus.RUNNING) {
            history.setImportStatus(ImportStatus.FAILED);
            history.setErrorMsg(errorMsg);
        }
        return history.getObjectKey();
    }
}
