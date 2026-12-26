package com.aitutor.app.learning.error;

import com.aitutor.app.learning.transcription.application.TranscriptionException;
import com.aitutor.app.learning.transcription.web.TranscriptionController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = TranscriptionController.class)
class TranscriptionExceptionHandler {
    @ExceptionHandler(TranscriptionException.class)
    ProblemDetail handle(TranscriptionException exception) {
        HttpStatus status = switch (exception.kind()) {
            case EMPTY_AUDIO -> HttpStatus.BAD_REQUEST;
            case UNSUPPORTED_FORMAT -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case UNRECOGNIZED, TOO_LONG -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }
}
