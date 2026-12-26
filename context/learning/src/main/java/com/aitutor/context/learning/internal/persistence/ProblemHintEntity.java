package com.aitutor.context.learning.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.learning.problem.ProblemHint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "problem_hint")
public class ProblemHintEntity extends AuditedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long hintId;

    @Column(name = "problem_id", nullable = false)
    private long problemId;

    @Column(name = "hint_number", nullable = false)
    private int hintNumber;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    protected ProblemHintEntity() { }

    public static ProblemHintEntity fromDomain(long problemId, ProblemHint problemHint) {
        return new ProblemHintEntity(problemId, problemHint);
    }

    private ProblemHintEntity(long problemId, ProblemHint problemHint) {
        this.problemId = problemId;
        hintNumber = problemHint.hintNumber();
        content = problemHint.content();
    }

    public ProblemHint toDomain() {
        return new ProblemHint(hintNumber, content);
    }
}
