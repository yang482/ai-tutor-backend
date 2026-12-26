package com.aitutor.shared.web.error;

import com.aitutor.context.account.AccountException;
import com.aitutor.shared.web.auth.AuthController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = AuthController.class)
public class AccountExceptionHandler {
    @ExceptionHandler(AccountException.class)
    ProblemDetail handle(AccountException failure) {
        return problemDetail(failure);
    }

    public static ProblemDetail problemDetail(AccountException failure) {
        HttpStatus status = switch (failure.reason()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case DUPLICATE_ACCOUNT -> HttpStatus.CONFLICT;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
        };
        return ProblemDetail.forStatusAndDetail(status, failure.getMessage());
    }
}
