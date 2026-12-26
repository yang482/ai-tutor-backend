package com.aitutor.context.catalog.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.UUID;

@Entity
@IdClass(StudentLearningSubjectEntity.Key.class)
@Table(name = "student_learning_subject")
public class StudentLearningSubjectEntity extends AuditedEntity {
    @Id
    @Column(name = "student_id")
    private UUID studentId;

    @Id
    @Column(name = "subject_code", length = 32)
    private String subjectCode;

    protected StudentLearningSubjectEntity() { }

    StudentLearningSubjectEntity(UUID studentId, String subjectCode) {
        this.studentId = studentId;
        this.subjectCode = subjectCode;
    }

    String subjectCode() {
        return subjectCode;
    }

    public record Key(UUID studentId, String subjectCode) implements Serializable { }
}
