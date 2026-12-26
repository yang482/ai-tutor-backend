package com.aitutor.app.learning.error;

import com.aitutor.app.learning.parent.account.web.ParentRegistrationController;
import com.aitutor.app.learning.parent.account.web.ParentStudentController;
import com.aitutor.app.learning.parent.session.web.ParentSessionController;
import com.aitutor.app.learning.parent.subject.web.ParentStudentSubjectController;
import com.aitutor.context.account.AccountException;
import com.aitutor.shared.web.error.AccountExceptionHandler;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {
    ParentRegistrationController.class, ParentStudentController.class, ParentStudentSubjectController.class,
    ParentSessionController.class})
class ParentAccountExceptionHandler {
    @ExceptionHandler(AccountException.class)
    ProblemDetail handle(AccountException failure) {
        return AccountExceptionHandler.problemDetail(failure);
    }
}
