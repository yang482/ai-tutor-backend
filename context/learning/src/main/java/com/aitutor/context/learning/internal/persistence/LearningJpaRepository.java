package com.aitutor.context.learning.internal.persistence;

import com.aitutor.context.account.AccountRole;
import com.aitutor.context.catalog.LearningSubject;
import com.aitutor.context.catalog.SubjectAvailability;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.problem.ProblemAttempt;
import com.aitutor.context.learning.problem.ProblemHint;
import com.aitutor.context.learning.session.LearningRepository;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.StudentSchooling;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class LearningJpaRepository implements LearningRepository {
    @PersistenceContext
    private EntityManager entities;

    @Override
    public Optional<StudentSchooling> findStudentSchooling(UUID studentId) {
        // 계정 엔티티는 account 영역 내부에 있으므로 테이블을 직접 읽는다.
        var result = entities.createNativeQuery("""
            select school_level, grade from user_account
            where id = ?1 and role = ?2 and school_level is not null and grade is not null
            """, Tuple.class)
            .setParameter(1, studentId)
            .setParameter(2, AccountRole.STUDENT.name())
            .getSingleResultOrNull();
        return Optional.ofNullable((Tuple) result).map(row -> new StudentSchooling(
            StudentSchooling.SchoolLevel.valueOf(row.get(0, String.class)), row.get(1, Number.class).intValue()));
    }

    @Override
    public List<LearningSubject> findListedSubjects(UUID studentId) {
        return subjectAvailabilities("""
            join student_learning_subject assignment on assignment.student_id = student.id
            join learning_subject subject on subject.code = assignment.subject_code
            where student.id = ?1 and student.role = ?2
            order by subject.display_order, subject.code
            """, studentId).stream()
            .filter(SubjectAvailability::listed)
            .map(SubjectAvailability::subject)
            .toList();
    }

    @Override
    public Optional<LearningSubject> findSubject(String subjectCode) {
        return Optional.ofNullable(entities.find(LearningSubjectView.class, subjectCode))
            .map(LearningSubjectView::toDomain);
    }

    @Override
    public Optional<SubjectAvailability> findSubjectAvailability(UUID studentId, String subjectCode, boolean lock) {
        if (lock) {
            // 부모의 과목 지정·학교급 변경은 학생 행을, 관리자의 과목 변경은 과목 행을 잠그므로 같은 순서로 기다린다.
            entities.createNativeQuery("select id from user_account where id = ?1 for update")
                .setParameter(1, studentId)
                .getResultList();
            entities.createNativeQuery("select code from learning_subject where code = ?1 for update")
                .setParameter(1, subjectCode)
                .getResultList();
        }
        // 스칼라 조회라 AI 호출 전에 읽은 엔티티와 관계없이 커밋된 값을 읽는다.
        return subjectAvailabilities("""
            join learning_subject subject on subject.code = ?3
            where student.id = ?1 and student.role = ?2
            """, studentId, subjectCode).stream().findFirst();
    }

    // 계정과 과목 지정은 다른 영역의 테이블이므로 엔티티 없이 직접 읽는다.
    private List<SubjectAvailability> subjectAvailabilities(String filter, UUID studentId, String... subjectCode) {
        var query = entities.createNativeQuery("""
            select subject.code, subject.name, subject.visible, subject.enabled,
                exists(select 1 from student_learning_subject assigned_subject
                    where assigned_subject.student_id = student.id
                        and assigned_subject.subject_code = subject.code) assigned,
                exists(select 1 from learning_subject_school_level school_level_subject
                    where school_level_subject.school_level = student.school_level
                        and school_level_subject.subject_code = subject.code) school_level_applies
            from user_account student
            """ + filter, Tuple.class)
            .setParameter(1, studentId)
            .setParameter(2, AccountRole.STUDENT.name());
        if (subjectCode.length > 0) {
            query.setParameter(3, subjectCode[0]);
        }
        List<?> rows = query.getResultList();
        return rows.stream()
            .map(Tuple.class::cast)
            .map(row -> new SubjectAvailability(
                new LearningSubject(row.get(0, String.class), row.get(1, String.class), row.get(2, Boolean.class),
                    row.get(3, Boolean.class)),
                row.get(4, Boolean.class), row.get(5, Boolean.class)))
            .toList();
    }

    @Override
    public LearningSession insertSession(LearningSession learningSession, UUID ownerId) {
        var entity = LearningSessionEntity.fromDomain(learningSession, ownerId);
        entities.persist(entity);
        return entity.toDomain(entities.find(LearningSubjectView.class, learningSession.subjectCode()),
            learningSession.subjectPermitted());
    }

    @Override
    public List<LearningSession> findSessions(UUID ownerId, int offset, int limit) {
        return findSessions(ownerId, "", "learningSession.sessionId", offset, limit);
    }

    @Override
    public List<LearningSession> findActiveSessions(UUID ownerId, int offset, int limit) {
        return findSessions(ownerId, "and learningSession.state <> %s.COMPLETED"
            .formatted(LearningSession.State.class.getName()), "learningSession.sessionId", offset, limit);
    }

    @Override
    public List<LearningSession> findSessionsByRecentActivity(UUID ownerId, int offset, int limit) {
        return findSessions(ownerId, "", "learningSession.lastActivityAt desc, learningSession.sessionId", offset, limit);
    }

    private List<LearningSession> findSessions(UUID ownerId, String condition, String order, int offset, int limit) {
        return entities.createQuery("""
            select learningSession from LearningSessionEntity learningSession join fetch learningSession.subject
            where learningSession.ownerId = :ownerId %s
            order by %s
            """.formatted(condition, order), LearningSessionEntity.class)
            .setParameter("ownerId", ownerId)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList()
            .stream()
            .map(LearningSessionEntity::toDomain)
            .toList();
    }

    @Override
    public Optional<LearningSession> findSession(UUID ownerId, UUID sessionId, boolean lock) {
        var learningSessionQuery = entities.createQuery("""
            select learningSession from LearningSessionEntity learningSession %s
            where learningSession.sessionId = :sessionId and learningSession.ownerId = :ownerId
            """.formatted(lock ? "" : "join fetch learningSession.subject"), LearningSessionEntity.class)
            .setParameter("sessionId", sessionId)
            .setParameter("ownerId", ownerId);
        if (lock) {
            // PostgreSQL에서 Hibernate는 PESSIMISTIC_WRITE를 FOR NO KEY UPDATE로 실행한다. 이 잠금은 외래 키 검사의
            // FOR KEY SHARE와 충돌하지 않으므로 학생의 AI 호출 중에도 부모 메시지를 이 세션에 추가할 수 있다.
            learningSessionQuery.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        }
        return Optional.ofNullable(learningSessionQuery.getSingleResultOrNull()).map(LearningSessionEntity::toDomain);
    }

    @Override
    public LearningSession renameSession(UUID sessionId, String title) {
        var learningSessionEntity = entities.find(LearningSessionEntity.class, sessionId);
        learningSessionEntity.rename(title);
        return learningSessionEntity.toDomain();
    }

    @Override
    public void deleteSession(UUID sessionId) {
        entities.createNativeQuery("""
            delete from problem_hint where problem_id in (select id from problem where session_id = :sessionId)
            """)
            .setParameter("sessionId", sessionId)
            .executeUpdate();
        entities.createNativeQuery("delete from problem_attempt where session_id = :sessionId")
            .setParameter("sessionId", sessionId)
            .executeUpdate();
        entities.createNativeQuery("delete from conversation_message where session_id = :sessionId")
            .setParameter("sessionId", sessionId)
            .executeUpdate();
        entities.createNativeQuery("delete from problem where session_id = :sessionId")
            .setParameter("sessionId", sessionId)
            .executeUpdate();
        entities.remove(entities.find(LearningSessionEntity.class, sessionId));
    }

    @Override
    public LearningSession updateSession(LearningSession learningSession, long activeProblemId) {
        var learningSessionEntity = entities.find(LearningSessionEntity.class, learningSession.sessionId());
        learningSessionEntity.updateFromDomain(learningSession, activeProblemId);
        learningSessionEntity.recordActivity();
        return learningSessionEntity.toDomain();
    }

    @Override
    public Instant recordSessionActivity(UUID sessionId) {
        return entities.find(LearningSessionEntity.class, sessionId).recordActivity();
    }

    @Override
    public Optional<Problem> findActiveProblem(UUID sessionId) {
        var learningSessionEntity = entities.find(LearningSessionEntity.class, sessionId);
        return Optional.ofNullable(learningSessionEntity)
            .map(LearningSessionEntity::activeProblemId)
            .flatMap(problemId -> findProblem(sessionId, problemId));
    }

    @Override
    public Optional<Problem> findProblem(UUID sessionId, long problemId) {
        return Optional.ofNullable(entities.find(ProblemEntity.class, problemId))
            .map(ProblemEntity::toDomain)
            .filter(problem -> problem.sessionId().equals(sessionId));
    }

    @Override
    public List<Problem> findProblems(UUID sessionId) {
        return entities.createQuery("""
            select problem from ProblemEntity problem where problem.sessionId = :sessionId
            order by problem.problemId
            """, ProblemEntity.class)
            .setParameter("sessionId", sessionId)
            .getResultList()
            .stream()
            .map(ProblemEntity::toDomain)
            .toList();
    }

    @Override
    public Problem saveProblem(Problem problem) {
        if (problem.problemId() == null) {
            var problemEntity = ProblemEntity.fromDomain(problem);
            entities.persist(problemEntity);
            entities.find(LearningSessionEntity.class, problem.sessionId()).initializeTitle(problem.statement());
            return problemEntity.toDomain();
        }
        var problemEntity = entities.find(ProblemEntity.class, problem.problemId());
        problemEntity.updateFromDomain(problem);
        return problemEntity.toDomain();
    }

    @Override
    public void saveProblemAttempt(ProblemAttempt problemAttempt) {
        entities.persist(ProblemAttemptEntity.fromDomain(problemAttempt));
    }

    @Override
    public void saveHint(long problemId, ProblemHint problemHint) {
        entities.persist(ProblemHintEntity.fromDomain(problemId, problemHint));
    }

    @Override
    public List<ProblemHint> findProblemHints(long problemId) {
        return entities.createQuery("""
            select problemHint from ProblemHintEntity problemHint where problemHint.problemId = :problemId
            order by problemHint.hintNumber
            """, ProblemHintEntity.class)
            .setParameter("problemId", problemId)
            .getResultList()
            .stream()
            .map(ProblemHintEntity::toDomain)
            .toList();
    }

    @Override
    public Optional<String> findImageKey(long problemId) {
        return Optional.ofNullable(entities.find(ProblemEntity.class, problemId).sourceImageKey());
    }

    @Override
    public List<String> findImageKeys(UUID sessionId) {
        return entities.createQuery("""
            select problem.sourceImageKey from ProblemEntity problem
            where problem.sessionId = :sessionId and problem.sourceImageKey is not null
            """, String.class)
            .setParameter("sessionId", sessionId)
            .getResultList();
    }

    @Override
    public void setImageKey(long problemId, String key) {
        entities.find(ProblemEntity.class, problemId).setSourceImageKey(key);
    }

    @Override
    public ConversationMessage saveProblemMessage(Problem problem, Long studentMessageId) {
        var existing = entities.createQuery("""
            select message from ConversationMessageEntity message
            where message.sessionId = :sessionId and message.problem.problemId = :problemId
            """, ConversationMessageEntity.class)
            .setParameter("sessionId", problem.sessionId())
            .setParameter("problemId", problem.problemId())
            .getResultList();
        var message = existing.isEmpty() ? null : existing.getFirst();
        if (message == null && studentMessageId != null) {
            message = entities.find(ConversationMessageEntity.class, studentMessageId);
        }
        boolean newMessage = message == null;
        if (newMessage) {
            message = ConversationMessageEntity.fromDomain(problem.sessionId(),
                new ConversationMessage(ConversationMessage.Role.STUDENT, problem.statement()));
        }
        message.linkProblem(entities.find(ProblemEntity.class, problem.problemId()));
        if (newMessage) {
            entities.persist(message);
        }
        return message.toDomain();
    }

    @Override
    public ConversationMessage appendConversationMessage(UUID sessionId, ConversationMessage conversationMessage) {
        var entity = ConversationMessageEntity.fromDomain(sessionId, conversationMessage);
        entities.persist(entity);
        return entity.toDomain();
    }

    @Override
    public List<ConversationMessage> findConversationMessages(UUID sessionId, long offset, int limit) {
        return findMessagePage("""
            select session_message.* from conversation_message session_message where session_id = ?1
            order by id offset ?2 rows fetch next ?3 rows only
            """, sessionId, offset, limit);
    }

    @Override
    public List<ConversationMessage> findConversationMessagesFromLatest(UUID sessionId, long offset, int limit) {
        // Select the newest page, then return it oldest first.
        return findMessagePage("""
            select latest_message_page.* from (
                select session_message.* from conversation_message session_message where session_id = ?1
                order by id desc offset ?2 rows fetch next ?3 rows only
            ) latest_message_page order by latest_message_page.id
            """, sessionId, offset, limit);
    }

    // The HTTP API accepts a long offset, while JPA setFirstResult accepts an int, so the page is bound in SQL.
    private List<ConversationMessage> findMessagePage(String sql, UUID sessionId, long offset, int limit) {
        List<?> conversationMessageEntities = entities.createNativeQuery(sql, ConversationMessageEntity.class)
            .setParameter(1, sessionId)
            .setParameter(2, offset)
            .setParameter(3, limit)
            .getResultList();
        return conversationMessageEntities.stream()
            .map(ConversationMessageEntity.class::cast)
            .map(ConversationMessageEntity::toDomain)
            .toList();
    }

    @Override
    public List<ConversationMessage> findConversationMessagesBefore(UUID sessionId, long beforeMessageId, int limit) {
        return findMessagesBefore(sessionId, beforeMessageId, limit, false);
    }

    @Override
    public ConversationMessage appendParentMessage(UUID sessionId, UUID parentId, String content) {
        var entity = ConversationMessageEntity.parentMessage(sessionId, parentId, content);
        entities.persist(entity);
        return entity.toDomain();
    }

    @Override
    public void markParentMessagesRead(UUID sessionId, UUID studentId, long lastMessageId) {
        entities.createNativeQuery("""
            update conversation_message
            set student_read_at = :readAt, updated_at = :readAt, updated_by = :studentId
            where session_id = :sessionId and role = 'PARENT' and id <= :lastMessageId and student_read_at is null
            """)
            .setParameter("readAt", Instant.now())
            .setParameter("studentId", studentId.toString())
            .setParameter("sessionId", sessionId)
            .setParameter("lastMessageId", lastMessageId)
            .executeUpdate();
    }

    @Override
    public Optional<ConversationMessage> findLatestLearningMessage(UUID sessionId) {
        return findMessagesBefore(sessionId, Long.MAX_VALUE, 1, true).stream().findFirst();
    }

    @Override
    public List<ConversationMessage> findLearningMessagesBefore(UUID sessionId, long beforeMessageId, int limit) {
        return findMessagesBefore(sessionId, beforeMessageId, limit, true);
    }

    /** 이전 메시지 중 최신 limit개를 오래된 순으로 돌려준다. */
    private List<ConversationMessage> findMessagesBefore(UUID sessionId, long beforeMessageId, int limit,
                                                         boolean learningOnly) {
        var query = entities.createQuery("""
            select message from ConversationMessageEntity message left join fetch message.problem
            where message.sessionId = :sessionId and message.messageId < :before %s
            order by message.messageId desc
            """.formatted(learningOnly ? "and message.role <> :parent" : ""), ConversationMessageEntity.class)
            .setParameter("sessionId", sessionId)
            .setParameter("before", beforeMessageId)
            .setMaxResults(limit);
        if (learningOnly) {
            query.setParameter("parent", ConversationMessage.Role.PARENT);
        }
        return query.getResultList()
            .reversed()
            .stream()
            .map(ConversationMessageEntity::toDomain)
            .toList();
    }
}
