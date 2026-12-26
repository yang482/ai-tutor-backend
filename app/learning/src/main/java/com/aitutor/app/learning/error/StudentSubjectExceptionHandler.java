package com.aitutor.app.learning.error;

import com.aitutor.app.learning.parent.subject.web.ParentStudentSubjectController;
import com.aitutor.context.catalog.SubjectCatalogException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ParentStudentSubjectController.class)
class StudentSubjectExceptionHandler {
    @ExceptionHandler(SubjectCatalogException.class)
    ProblemDetail handle(SubjectCatalogException exception) {
        HttpStatus status = switch (exception.kind()) {
            case INVALID_SUBJECT -> HttpStatus.BAD_REQUEST;
            case DUPLICATE_SUBJECT, SUBJECT_NOT_ASSIGNABLE -> HttpStatus.CONFLICT;
            case SUBJECT_NOT_FOUND -> HttpStatus.NOT_FOUND;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }
}
