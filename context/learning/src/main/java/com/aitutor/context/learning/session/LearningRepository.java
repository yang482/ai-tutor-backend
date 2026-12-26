package com.aitutor.context.learning.session;

import com.aitutor.context.catalog.LearningSubject;
import com.aitutor.context.catalog.SubjectAvailability;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.problem.ProblemAttempt;
import com.aitutor.context.learning.problem.ProblemHint;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LearningRepository {
    Optional<StudentSchooling> findStudentSchooling(UUID studentId);

    /** 학생 과목 목록. {@link SubjectAvailability#listed()}인 과목을 표시 순서와 과목 코드 순으로 돌려준다. */
    List<LearningSubject> findListedSubjects(UUID studentId);

    Optional<LearningSubject> findSubject(String subjectCode);

    /**
     * 학생에게 과목이 어떤 상태인지 읽는다. 학생이나 과목이 없으면 비어 있다. lock이 true이면 학생 행과 과목 행을
     * 트랜잭션이 끝날 때까지 잠그고 커밋된 최신 값을 읽는다.
     */
    Optional<SubjectAvailability> findSubjectAvailability(UUID studentId, String subjectCode, boolean lock);

    /** 저장한 세션을 돌려준다. 학습 활동 시각은 저장 시점으로 정해진다. */
    LearningSession insertSession(LearningSession learningSession, UUID ownerId);

    List<LearningSession> findSessions(UUID ownerId, int offset, int limit);

    /** 현재 상태가 {@code COMPLETED}가 아닌 세션만 {@link #findSessions}와 같은 순서로 돌려준다. */
    List<LearningSession> findActiveSessions(UUID ownerId, int offset, int limit);

    /** 완료된 세션을 포함한 전체를 최근 학습 활동 순(같으면 세션 ID 순)으로 돌려준다. */
    List<LearningSession> findSessionsByRecentActivity(UUID ownerId, int offset, int limit);

    /** When lock is true, callers must hold a transaction until the update completes. */
    Optional<LearningSession> findSession(UUID ownerId, UUID sessionId, boolean lock);

    LearningSession renameSession(UUID sessionId, String title);

    void deleteSession(UUID sessionId);

    LearningSession updateSession(LearningSession learningSession, long activeProblemId);

    /** 학습 활동 시각을 지금으로 바꾸고 그 시각을 돌려준다. */
    Instant recordSessionActivity(UUID sessionId);

    Optional<Problem> findActiveProblem(UUID sessionId);

    Optional<Problem> findProblem(UUID sessionId, long problemId);

    List<Problem> findProblems(UUID sessionId);

    Problem saveProblem(Problem problem);

    void saveProblemAttempt(ProblemAttempt problemAttempt);

    void saveHint(long problemId, ProblemHint problemHint);

    List<ProblemHint> findProblemHints(long problemId);

    Optional<String> findImageKey(long problemId);

    List<String> findImageKeys(UUID sessionId);

    void setImageKey(long problemId, String key);

    default ConversationMessage saveProblemMessage(Problem problem) {
        return saveProblemMessage(problem, null);
    }

    ConversationMessage saveProblemMessage(Problem problem, Long studentMessageId);

    ConversationMessage appendConversationMessage(UUID sessionId, ConversationMessage conversationMessage);

    List<ConversationMessage> findConversationMessages(UUID sessionId, long offset, int limit);

    List<ConversationMessage> findConversationMessagesFromLatest(UUID sessionId, long offset, int limit);

    List<ConversationMessage> findConversationMessagesBefore(UUID sessionId, long beforeMessageId, int limit);

    /** 부모 메시지를 저장한다. 세션 상태와 학습 활동 시각은 바꾸지 않는다. */
    ConversationMessage appendParentMessage(UUID sessionId, UUID parentId, String content);

    /** 지정한 메시지까지의 부모 메시지를 학생이 읽은 것으로 기록한다. 세션 행은 잠그지 않는다. */
    void markParentMessagesRead(UUID sessionId, UUID studentId, long lastMessageId);

    // 아래 학습 메시지 조회는 AI 문맥과 답변 대상을 고르는 데 쓰며, 개수 제한 전에 부모 메시지를 제외한다.

    Optional<ConversationMessage> findLatestLearningMessage(UUID sessionId);

    List<ConversationMessage> findLearningMessagesBefore(UUID sessionId, long beforeMessageId, int limit);
}
