package com.aitutor.app.learning.transcription.application;

public class TranscriptionException extends RuntimeException {
    public enum Kind { EMPTY_AUDIO, UNSUPPORTED_FORMAT, UNAVAILABLE, UNRECOGNIZED, TOO_LONG }

    private final Kind kind;

    TranscriptionException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
