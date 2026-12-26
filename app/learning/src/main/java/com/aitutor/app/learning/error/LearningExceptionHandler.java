package com.aitutor.app.learning.error;

import com.aitutor.app.learning.parent.session.web.ParentSessionController;
import com.aitutor.app.learning.study.web.LearningController;
import com.aitutor.app.learning.transcription.web.TranscriptionController;
import com.aitutor.context.learning.LearningException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.StringJoiner;

@RestControllerAdvice(assignableTypes = {
    LearningController.class, TranscriptionController.class, ParentSessionController.class})
class LearningExceptionHandler {
    private static final System.Logger LOG = System.getLogger(LearningExceptionHandler.class.getName());

    @ExceptionHandler(LearningException.class)
    ProblemDetail handle(LearningException exception) {
        HttpStatus status = switch (exception.kind()) {
            case SESSION_NOT_FOUND, PROBLEM_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_TRANSITION, SUBJECT_DISABLED -> HttpStatus.CONFLICT;
            case SUBJECT_NOT_PERMITTED -> HttpStatus.FORBIDDEN;
            case UNSUPPORTED_PROBLEM_PHOTO -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case UNREADABLE_PROBLEM_PHOTO -> HttpStatus.UNPROCESSABLE_CONTENT;
            case PHOTO_CONVERSION_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case AI_RESPONSE_FAILED -> HttpStatus.BAD_GATEWAY;
        };
        if (exception.kind() == LearningException.Kind.AI_RESPONSE_FAILED) {
            LOG.log(System.Logger.Level.WARNING, "AI request failed: {0}", describeCause(exception));
        }
        var problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
        if (exception.kind() == LearningException.Kind.SUBJECT_DISABLED
            || exception.kind() == LearningException.Kind.SUBJECT_NOT_PERMITTED) {
            problem.setProperty("code", exception.kind().name());
        }
        return problem;
    }

    /** 원인 예외의 종류와 발생 위치. 예외 메시지에는 학생 입력이나 키가 섞일 수 있어 남기지 않는다. */
    static String describeCause(LearningException exception) {
        if (exception.getCause() == null) {
            return "empty response";
        }
        var types = new StringJoiner(" < ");
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
            types.add(root.getClass().getName());
        }
        var trace = root.getStackTrace();
        return trace.length == 0 ? types.toString() : types + " at " + trace[0];
    }
}
