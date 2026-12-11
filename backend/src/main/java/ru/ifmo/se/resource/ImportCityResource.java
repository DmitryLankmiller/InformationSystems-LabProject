package ru.ifmo.se.resource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityPart;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import ru.ifmo.se.dto.response.ErrorDto;
import ru.ifmo.se.dto.response.ImportCityHistoryDto;
import ru.ifmo.se.exception.ErrorCodes;
import ru.ifmo.se.model.ImportCityHistory;
import ru.ifmo.se.service.ImportCityService;
import ru.ifmo.se.service.ImportHistoryService;
import ru.ifmo.se.service.ObjectStorageService;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Path("import")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
public class ImportCityResource {
    private static final Logger LOGGER = Logger.getLogger(ImportCityResource.class.getName());

    @Inject
    private ImportCityService importService;
    @Inject
    private ImportHistoryService historyService;
    @Inject
    private ObjectStorageService storage;
    @Context
    private SecurityContext securityContext;

    @GET
    @Path("history")
    public Response getImportHistory(
        @QueryParam("page") @DefaultValue("1") @Positive @Max(1_000_000) int page,
        @QueryParam("size") @DefaultValue("20") @Positive @Max(1000) int size) {
        String login = securityContext.getUserPrincipal().getName();
        return Response.ok(historyService.getImportHistory(page, size, login,
            securityContext.isUserInRole("ADMIN"))).build();
    }

    @GET
    @Path("history/{id}")
    public Response getImportHistoryById(@PathParam("id") @NotNull @Positive Integer id) {
        return Response.ok(ImportCityHistoryDto.from(getAccessibleHistory(id))).build();
    }

    @GET
    @Path("history/{id}/file")
    @Produces("text/csv")
    public Response downloadImportFile(@PathParam("id") @NotNull @Positive Integer id) {
        ImportCityHistory history = getAccessibleHistory(id);
        if (history.getObjectKey() == null) {
            return fileNotFound();
        }

        StreamingOutput file = output -> {
            try (InputStream input = openImportFile(history)) {
                input.transferTo(output);
            }
        };
        String fileName = history.getFileName().replaceAll("[\\\\/\\p{Cntrl}]", "_");
        String encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8)
            .replace("+", "%20").replace("*", "%2A");
        return Response.ok(file)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"import.csv\"; filename*=UTF-8''" + encodedName)
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .build();
    }

    private ImportCityHistory getAccessibleHistory(int id) {
        ImportCityHistory history = historyService.getImportHistoryById(id);
        String login = securityContext.getUserPrincipal().getName();
        if (!history.getUserLogin().equals(login) && !securityContext.isUserInRole("ADMIN")) {
            throw new ForbiddenException(Response.status(Response.Status.FORBIDDEN)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(ErrorDto.builder().code(ErrorCodes.FORBIDDEN)
                    .message("Нет доступа к чужой операции импорта.").build())
                .build());
        }
        return history;
    }

    private InputStream openImportFile(ImportCityHistory history) {
        try {
            return storage.download(history.getObjectKey());
        } catch (RuntimeException e) {
            if (e instanceof S3Exception s3 && s3.statusCode() == 404) {
                throw new WebApplicationException(fileNotFound());
            }
            LOGGER.log(Level.WARNING, "Не удалось скачать файл импорта " + history.getId(), e);
            throw new WebApplicationException(Response.status(Response.Status.SERVICE_UNAVAILABLE)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(ErrorDto.builder().code(ErrorCodes.INTERNAL_ERROR)
                    .message("Файловое хранилище недоступно.").build())
                .build());
        }
    }

    private Response fileNotFound() {
        return Response.status(Response.Status.NOT_FOUND)
            .type(MediaType.APPLICATION_JSON_TYPE)
            .entity(ErrorDto.builder().code(ErrorCodes.NO_ELEMENT)
                .message("Файл импорта не найден.").build())
            .build();
    }

    @POST
    @Path("accept")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    public Response acceptImportTask(@FormParam("import_csv") @NotNull EntityPart entityPart) {
        String login = securityContext.getUserPrincipal().getName();
        ImportCityHistory history = null;
        try (InputStream in = entityPart.getContent()) {
            history = importService.acceptImport(in,
                entityPart.getFileName().map(this::decodeMultipartFileName)
                    .orElseGet(() -> "new-import-" + UUID.randomUUID() + ".csv"),
                login);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Не удалось закрыть поток загруженного CSV-файла.", e);
        }
        return Response.accepted()
            .entity(ImportCityHistoryDto.from(history))
            .build();
    }

    private String decodeMultipartFileName(String fileName) {
        if (StandardCharsets.ISO_8859_1.newEncoder().canEncode(fileName)) {
            try {
                return StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(fileName.getBytes(StandardCharsets.ISO_8859_1))).toString();
            } catch (CharacterCodingException e) {
                return fileName;
            }
        }
        return fileName;
    }
}
