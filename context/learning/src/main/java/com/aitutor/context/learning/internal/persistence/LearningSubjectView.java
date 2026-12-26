package com.aitutor.context.learning.internal.persistence;

import com.aitutor.context.catalog.LearningSubject;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * 학습 영역이 읽는 과목 정보. 과목의 등록·수정은 catalog 영역의 엔티티가 맡으므로 여기서는 읽기만 한다.
 */
@Entity
@Immutable
@Table(name = "learning_subject")
public class LearningSubjectView {
    @Id
    @Column(name = "code", length = 32)
    private String subjectCode;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false)
    private boolean visible;

    @Column(nullable = false)
    private boolean enabled;

    protected LearningSubjectView() { }

    public boolean enabled() {
        return enabled;
    }

    public String name() {
        return name;
    }

    public LearningSubject toDomain() {
        return new LearningSubject(subjectCode, name, visible, enabled);
    }
}
