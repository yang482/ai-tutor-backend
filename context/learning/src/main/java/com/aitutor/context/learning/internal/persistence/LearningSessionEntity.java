package com.aitutor.context.learning.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.learning.session.LearningSession;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Formula;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "learning_session")
public class LearningSessionEntity extends AuditedEntity {
    @Id
    @Column(name = "id")
    private UUID sessionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private LearningSession.State state;

    @Column(name = "hint_count", nullable = false)
    private int hintCount;

    @Column(name = "active_problem_id")
    private Long activeProblemId;

    @Column(name = "subject_code", nullable = false, length = 32)
    private String subjectCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subject_code", insertable = false, updatable = false)
    private LearningSubjectView subject;

    // SubjectAvailability.permitted()와 같은 조건을 세션과 함께 읽는다.
    @Formula("""
        exists(select 1 from student_learning_subject assignment
            join user_account student on student.id = assignment.student_id
            join learning_subject_school_level applied on applied.school_level = student.school_level
                and applied.subject_code = assignment.subject_code
            where assignment.student_id = owner_id and assignment.subject_code = subject_code)
        """)
    private boolean subjectPermitted;

    @Formula("""
        (select count(*) from conversation_message parent_message
            where parent_message.session_id = id and parent_message.role = 'PARENT'
                and parent_message.student_read_at is null)
        """)
    private int unreadParentMessages;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt;

    @Column(nullable = false, length = LearningSession.MAX_TITLE_CODE_POINTS)
    private String title;

    @Column(name = "title_initialized", nullable = false)
    private boolean titleInitialized;

    protected LearningSessionEntity() { }

    public static LearningSessionEntity fromDomain(LearningSession learningSession, UUID ownerId) {
        return new LearningSessionEntity(learningSession, ownerId);
    }

    private LearningSessionEntity(LearningSession learningSession, UUID ownerId) {
        this.ownerId = ownerId;
        sessionId = learningSession.sessionId();
        subjectCode = learningSession.subjectCode();
        title = learningSession.title();
        updateFromDomain(learningSession, null);
        recordActivity();
    }

    public void rename(String title) {
        this.title = title;
        titleInitialized = true;
    }

    public void initializeTitle(String statement) {
        if (titleInitialized) {
            return;
        }
        String normalized = statement.replaceAll("(?U)\\s+", " ").strip();
        int length = Math.min(LearningSession.MAX_TITLE_CODE_POINTS, normalized.codePointCount(0, normalized.length()));
        if (length > 0) {
            title = normalized.substring(0, normalized.offsetByCodePoints(0, length));
        }
        titleInitialized = true;
    }

    public Instant recordActivity() {
        lastActivityAt = Instant.now();
        return lastActivityAt;
    }

    public void updateFromDomain(LearningSession learningSession, Long activeProblemId) {
        this.activeProblemId = activeProblemId;
        state = learningSession.state();
        hintCount = learningSession.hintCount();
    }

    public Long activeProblemId() {
        return activeProblemId;
    }

    public LearningSession toDomain() {
        return toDomain(subject, subjectPermitted);
    }

    /**
     * 새로 저장한 세션은 읽기 전용 과목 연관과 과목 조건이 비어 있으므로 따로 받는다. 연관에 넣으면 엔티티가
     * 변경된 것으로 보여 저장 직후 수정 감사 시각이 바뀐다.
     */
    public LearningSession toDomain(LearningSubjectView subject, boolean subjectPermitted) {
        return new LearningSession(sessionId, state, hintCount, subjectCode, title, subject == null || subject.enabled(),
            subjectPermitted, subject == null ? null : subject.name(), lastActivityAt,
            unreadParentMessages);
    }
}
