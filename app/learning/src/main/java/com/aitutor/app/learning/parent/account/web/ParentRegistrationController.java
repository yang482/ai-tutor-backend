package com.aitutor.app.learning.parent.account.web;

import com.aitutor.app.learning.parent.account.web.request.RegisterRequest;
import com.aitutor.context.account.AccountService;
import com.aitutor.context.account.registration.RegistrationCommand;
import com.aitutor.shared.web.auth.response.ProfileResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ParentRegistrationController {
    private final AccountService accounts;

    ParentRegistrationController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping(value = "/api/auth/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ProfileResponse register(@RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        var command = new RegistrationCommand(request.loginId(), request.nickname(), request.password());
        return ProfileResponse.from(accounts.register(command, httpRequest.getRemoteAddr()));
    }
}
