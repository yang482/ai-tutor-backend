package com.aitutor.context.learning;

public final class LearningException extends RuntimeException {
    public enum Kind {
        SESSION_NOT_FOUND,
        PROBLEM_NOT_FOUND,
        INVALID_TRANSITION,
        SUBJECT_DISABLED,
        SUBJECT_NOT_PERMITTED,
        UNSUPPORTED_PROBLEM_PHOTO,
        UNREADABLE_PROBLEM_PHOTO,
        PHOTO_CONVERSION_UNAVAILABLE,
        AI_RESPONSE_FAILED
    }

    private final Kind kind;

    public LearningException(Kind kind, String message) {
        this(kind, message, null);
    }

    public LearningException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
