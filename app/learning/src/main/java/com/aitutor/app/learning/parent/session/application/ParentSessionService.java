package com.aitutor.app.learning.parent.session.application;

import com.aitutor.app.learning.study.application.LearningSessionChanges;
import com.aitutor.context.account.AccountService;
import com.aitutor.context.learning.LearningException;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.ProblemHint;
import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import com.aitutor.context.learning.session.LearningRepository;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.LearningSessionResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.aitutor.context.learning.LearningException.Kind.PROBLEM_NOT_FOUND;
import static com.aitutor.context.learning.LearningException.Kind.SESSION_NOT_FOUND;
import static com.aitutor.context.learning.LearningException.Kind.SUBJECT_DISABLED;

/**
 * 부모가 연결된 학생의 학습 내역을 읽고 메시지를 보낸다. 열람은 부모 연결, 세션의 학생 소유권,
 * 문제 소속 순으로 확인하고 어느 하나라도 맞지 않으면 없는 대상처럼 다룬다. 완료된 세션에도 같다.
 * 세션 행을 잠그지 않으므로 학생의 AI 호출을 기다리지 않고 커밋된 상태를 읽는다.
 */
@Service
public class ParentSessionService {
    private final AccountService accounts;
    private final LearningRepository repository;
    private final ProblemImageStoragePort images;
    private final LearningSessionChanges changes;

    ParentSessionService(AccountService accounts, LearningRepository repository, ProblemImageStoragePort images,
                         LearningSessionChanges changes) {
        this.accounts = accounts;
        this.repository = repository;
        this.images = images;
        this.changes = changes;
    }

    /**
     * 부모 메시지를 타임라인에 저장한다. 세션 상태, 학습 활동 시각, AI 문맥은 바꾸지 않는다.
     *
     * <p>학생의 튜터 응답은 AI 호출 동안 세션 행을 잠그고 있으므로 여기서는 세션 행을 잠그지 않고 커밋된 상태로
     * 권한을 확인한다. 그래서 학생이 답변을 기다리는 중에도 부모 메시지가 바로 저장되고 전달된다.
     */
    @Transactional
    public ConversationMessage sendMessage(UUID parentId, UUID studentId, UUID sessionId, String content) {
        var session = verifySessionAccess(parentId, studentId, sessionId);
        if (!session.subjectEnabled()) {
            throw new LearningException(SUBJECT_DISABLED, "사용이 중지된 과목입니다.");
        }
        return changes.messageSaved(sessionId, repository.appendParentMessage(sessionId, parentId, content));
    }

    /** {@code includeCompleted}이면 완료된 세션을 포함해 최근 학습 순으로, 아니면 진행 중 세션만 돌려준다. */
    @Transactional(readOnly = true)
    public List<LearningSession> sessions(UUID parentId, UUID studentId, boolean includeCompleted, int offset,
                                          int limit) {
        accounts.student(parentId, studentId);
        return includeCompleted
            ? repository.findSessionsByRecentActivity(studentId, offset, limit)
            : repository.findActiveSessions(studentId, offset, limit);
    }

    /** 세션 열람과 구독 권한을 확인한다. 세션 상태와 관계없이 부모 연결과 학생 소유권만 본다. */
    @Transactional(readOnly = true)
    public LearningSession verifySessionAccess(UUID parentId, UUID studentId, UUID sessionId) {
        accounts.student(parentId, studentId);
        return repository.findSession(studentId, sessionId, false)
            .orElseThrow(() -> new LearningException(SESSION_NOT_FOUND, "학습 세션을 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public LearningSessionResult get(UUID parentId, UUID studentId, UUID sessionId) {
        var session = verifySessionAccess(parentId, studentId, sessionId);
        return new LearningSessionResult(session, repository.findActiveProblem(sessionId).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> history(UUID parentId, UUID studentId, UUID sessionId, long offset, int limit) {
        verifySessionAccess(parentId, studentId, sessionId);
        return repository.findConversationMessages(sessionId, offset, limit);
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> historyFromLatest(UUID parentId, UUID studentId, UUID sessionId, long offset,
                                                       int limit) {
        verifySessionAccess(parentId, studentId, sessionId);
        return repository.findConversationMessagesFromLatest(sessionId, offset, limit);
    }

    @Transactional(readOnly = true)
    public List<ConversationMessage> historyBefore(UUID parentId, UUID studentId, UUID sessionId,
                                                   long beforeMessageId, int limit) {
        verifySessionAccess(parentId, studentId, sessionId);
        return repository.findConversationMessagesBefore(sessionId, beforeMessageId, limit);
    }

    @Transactional(readOnly = true)
    public List<ProblemHint> problemHints(UUID parentId, UUID studentId, UUID sessionId, long problemId) {
        verifySessionAccess(parentId, studentId, sessionId);
        requireProblem(sessionId, problemId);
        return repository.findProblemHints(problemId);
    }

    @Transactional(readOnly = true)
    public ProblemImageStoragePort.Image image(UUID parentId, UUID studentId, UUID sessionId, long problemId) {
        verifySessionAccess(parentId, studentId, sessionId);
        requireProblem(sessionId, problemId);
        return repository.findImageKey(problemId).flatMap(images::read)
            .orElseThrow(() -> new LearningException(PROBLEM_NOT_FOUND, "저장된 문제 사진이 없어요."));
    }

    private void requireProblem(UUID sessionId, long problemId) {
        if (repository.findProblem(sessionId, problemId).isEmpty()) {
            throw new LearningException(PROBLEM_NOT_FOUND, "이 채팅방에서 문제를 찾을 수 없습니다.");
        }
    }
}
