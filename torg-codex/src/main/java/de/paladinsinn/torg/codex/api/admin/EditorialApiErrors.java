package de.paladinsinn.torg.codex.api.admin;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalogException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

/**
 * Translates editorial outcomes into machine-readable problem responses of the admin API. Responses never echo
 * protected source, submitted drafts or credentials, and missing or out-of-scope records look identical.
 */
@RestControllerAdvice(assignableTypes = EditorialCatalogApiController.class)
@RequiredArgsConstructor
public class EditorialApiErrors {
    private final EditorialApiMapper mapper;

    /** An update without the required {@code If-Match} precondition. */
    static final class MissingRevisionException extends RuntimeException {
        MissingRevisionException() {
            super("Missing If-Match", null, false, false);
        }
    }

    @ExceptionHandler(EditorialCatalogException.class)
    ResponseEntity<EditorialApiDtos.Problem> editorial(EditorialCatalogException failure) {
        HttpStatus status = switch (failure.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DENIED -> HttpStatus.FORBIDDEN;
            case STALE -> HttpStatus.PRECONDITION_FAILED;
            case INVALID -> HttpStatus.UNPROCESSABLE_CONTENT;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        return problem(status, failure.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                failure.getMessage(), mapper.toIssueDtos(failure.issues()));
    }

    @ExceptionHandler(MissingRevisionException.class)
    ResponseEntity<EditorialApiDtos.Problem> missingRevision() {
        return problem(HttpStatus.PRECONDITION_REQUIRED, "precondition-required",
                "Send the record's current ETag in If-Match.", List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<EditorialApiDtos.Problem> mismatch(MethodArgumentTypeMismatchException failure) {
        if ("id".equals(failure.getName())) {
            return editorial(EditorialCatalogException.notFound());
        }
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid", "A request parameter is invalid.",
                List.of(new EditorialApiDtos.Issue(failure.getName(), "type", "The value has the wrong format.")));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    ResponseEntity<EditorialApiDtos.Problem> unreadable() {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid", "The request body is not a valid change.", List.of());
    }

    static ResponseEntity<EditorialApiDtos.Problem> problem(HttpStatus status, String code, String message,
                                                            List<EditorialApiDtos.Issue> issues) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore().cachePrivate())
                .contentType(MediaType.parseMediaType(EditorialCatalogApiController.MEDIA_TYPE))
                .body(new EditorialApiDtos.Problem(code, message, issues));
    }
}
