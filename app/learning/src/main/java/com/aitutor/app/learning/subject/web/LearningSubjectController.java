package com.aitutor.app.learning.subject.web;

import com.aitutor.app.learning.study.application.LearningOrchestrator;
import com.aitutor.app.learning.subject.web.response.SubjectResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
public class LearningSubjectController {
    private final LearningOrchestrator learning;

    public LearningSubjectController(LearningOrchestrator learning) {
        this.learning = learning;
    }

    @GetMapping("/api/learning/subjects")
    public List<SubjectResponse> subjects(Principal principal) {
        return learning.subjects(UUID.fromString(principal.getName())).stream()
            .map(learningSubject -> new SubjectResponse(learningSubject.subjectCode(), learningSubject.name(),
                learningSubject.enabled()))
            .toList();
    }
}
