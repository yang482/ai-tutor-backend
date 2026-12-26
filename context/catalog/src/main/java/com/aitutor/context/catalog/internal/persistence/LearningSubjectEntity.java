package com.aitutor.context.catalog.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.catalog.LearningSubject;
import com.aitutor.context.catalog.SubjectCatalogData;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "learning_subject")
public class LearningSubjectEntity extends AuditedEntity {
    @Id
    @Column(name = "code", length = 32)
    private String subjectCode;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false)
    private boolean visible;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(nullable = false)
    private boolean enabled;

    @ElementCollection
    @CollectionTable(name = "learning_subject_school_level", joinColumns = @JoinColumn(name = "subject_code"))
    @Column(name = "school_level", nullable = false, length = 16)
    @Enumerated(EnumType.STRING)
    private Set<SchoolLevel> schoolLevels = new HashSet<>();

    protected LearningSubjectEntity() { }

    public static LearningSubjectEntity create(String subjectCode, String name, boolean visible, boolean enabled,
                                               int displayOrder, Set<SchoolLevel> schoolLevels) {
        var subject = new LearningSubjectEntity();
        subject.subjectCode = subjectCode;
        subject.update(name, visible, enabled, displayOrder, schoolLevels);
        return subject;
    }

    public void update(String name, Boolean visible, Boolean enabled, Integer displayOrder, Set<SchoolLevel> schoolLevels) {
        if (name != null) {
            this.name = name;
        }
        if (visible != null) {
            this.visible = visible;
        }
        if (enabled != null) {
            this.enabled = enabled;
        }
        if (displayOrder != null) {
            this.displayOrder = displayOrder;
        }
        if (schoolLevels != null && !this.schoolLevels.equals(schoolLevels)) {
            this.schoolLevels.clear();
            this.schoolLevels.addAll(schoolLevels);
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public SubjectCatalogData toSubjectCatalogData() {
        return new SubjectCatalogData(subjectCode, name, visible, enabled, displayOrder,
            schoolLevels.stream().sorted().toList());
    }

    public LearningSubject toDomain() {
        return new LearningSubject(subjectCode, name, visible, enabled);
    }
}
