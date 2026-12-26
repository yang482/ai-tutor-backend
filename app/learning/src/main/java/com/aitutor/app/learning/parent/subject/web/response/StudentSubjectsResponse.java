package com.aitutor.app.learning.parent.subject.web.response;

import com.aitutor.app.learning.parent.subject.application.StudentSubjects;

import java.util.List;

public record StudentSubjectsResponse(List<EligibleSubject> eligibleSubjects, List<String> assignedSubjectCodes) {
    public static StudentSubjectsResponse from(StudentSubjects subjects) {
        return new StudentSubjectsResponse(subjects.eligibleSubjects().stream()
            .map(subject -> new EligibleSubject(subject.subjectCode(), subject.name(), subject.enabled()))
            .toList(), subjects.assignedSubjectCodes());
    }

    public record EligibleSubject(String subjectCode, String name, boolean enabled) { }
}
