package com.aitutor.context.account;

public final class AccountException extends RuntimeException {
    public enum Reason { INVALID_INPUT, DUPLICATE_ACCOUNT, RATE_LIMITED, FORBIDDEN, NOT_FOUND }

    private final Reason reason;

    AccountException(Reason reason) {
        this(reason, null);
    }

    AccountException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
