package com.aitutor.app.admin.error;

import com.aitutor.app.admin.subject.web.AdminSubjectController;
import com.aitutor.context.catalog.SubjectCatalogException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = AdminSubjectController.class)
class SubjectCatalogExceptionHandler {
    @ExceptionHandler(SubjectCatalogException.class)
    ProblemDetail handle(SubjectCatalogException exception) {
        HttpStatus status = switch (exception.kind()) {
            case INVALID_SUBJECT -> HttpStatus.BAD_REQUEST;
            case DUPLICATE_SUBJECT -> HttpStatus.CONFLICT;
            case SUBJECT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case SUBJECT_NOT_ASSIGNABLE -> HttpStatus.CONFLICT;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }
}
