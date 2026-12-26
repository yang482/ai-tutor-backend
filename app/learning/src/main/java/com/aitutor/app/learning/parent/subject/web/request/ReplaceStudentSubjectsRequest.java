package com.aitutor.app.learning.parent.subject.web.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import java.util.List;

public record ReplaceStudentSubjectsRequest(List<String> subjectCodes) {
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported student subject field: " + name);
    }
}
