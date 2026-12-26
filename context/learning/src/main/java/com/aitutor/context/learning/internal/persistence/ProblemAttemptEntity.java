package com.aitutor.context.learning.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.learning.problem.ProblemAttempt;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "problem_attempt")
public class ProblemAttemptEntity extends AuditedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long attemptId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "problem_id")
    private Long problemId;

    @Column(nullable = false, columnDefinition = "text")
    private String submission;

    @Column(nullable = false, columnDefinition = "text")
    private String feedback;

    protected ProblemAttemptEntity() { }

    public static ProblemAttemptEntity fromDomain(ProblemAttempt problemAttempt) {
        return new ProblemAttemptEntity(problemAttempt);
    }

    private ProblemAttemptEntity(ProblemAttempt problemAttempt) {
        sessionId = problemAttempt.sessionId();
        problemId = problemAttempt.problemId();
        submission = problemAttempt.submission();
        feedback = problemAttempt.feedback();
    }
}
