package com.aitutor.context.learning.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.session.LearningSession;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "problem")
public class ProblemEntity extends AuditedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long problemId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(nullable = false, columnDefinition = "text")
    private String statement;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private LearningSession.State state;

    @Column(name = "hint_count", nullable = false)
    private int hintCount;

    @Column(name = "source_image_key", length = 40)
    private String sourceImageKey;

    public String sourceImageKey() {
        return sourceImageKey;
    }

    public void setSourceImageKey(String key) {
        sourceImageKey = key;
    }

    protected ProblemEntity() { }

    public static ProblemEntity fromDomain(Problem problem) {
        return new ProblemEntity(problem);
    }

    private ProblemEntity(Problem problem) {
        sessionId = problem.sessionId();
        updateFromDomain(problem);
    }

    public void updateFromDomain(Problem problem) {
        statement = problem.statement();
        state = problem.state();
        hintCount = problem.hintCount();
    }

    public Problem toDomain() {
        return new Problem(problemId, sessionId, statement, state, hintCount);
    }
}
