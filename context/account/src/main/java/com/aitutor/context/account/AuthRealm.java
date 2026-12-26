package com.aitutor.context.account;

public enum AuthRealm {
    LEARNING("ai-tutor", "ai-tutor-learning-api"),
    ADMIN("ai-tutor-admin", "ai-tutor-admin-api");

    private final String issuer;
    private final String audience;

    AuthRealm(String issuer, String audience) {
        this.issuer = issuer;
        this.audience = audience;
    }

    public String issuer() {
        return issuer;
    }

    public String audience() {
        return audience;
    }

    public boolean allows(AccountRole role) {
        return switch (this) {
            case LEARNING -> role == AccountRole.PARENT || role == AccountRole.STUDENT;
            case ADMIN -> role == AccountRole.ADMIN;
        };
    }
}
