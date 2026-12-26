package com.aitutor.context.catalog;

public class SubjectCatalogException extends RuntimeException {
    public enum Kind { INVALID_SUBJECT, DUPLICATE_SUBJECT, SUBJECT_NOT_FOUND, SUBJECT_NOT_ASSIGNABLE }

    private final Kind kind;

    public SubjectCatalogException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
