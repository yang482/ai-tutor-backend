package com.aitutor.app.learning.parent.account.web.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;

public record RegisterRequest(String loginId, String nickname, String password) {
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported registration field: " + name);
    }
}
