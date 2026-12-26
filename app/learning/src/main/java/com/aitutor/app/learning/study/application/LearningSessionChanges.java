package com.aitutor.app.learning.study.application;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;
import com.aitutor.context.learning.session.LearningSessionResult;
import com.aitutor.context.learning.tutor.TutorTurnResult;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 세션을 바꾸는 서비스가 변경 알림을 요청하는 공통 경로. 변경을 저장하는 트랜잭션 안에서 호출하며,
 * 알림은 커밋된 뒤에만 구독자에게 전달되고 롤백되면 버려진다.
 */
@Component
public class LearningSessionChanges {
    private final ApplicationEventPublisher events;

    LearningSessionChanges(ApplicationEventPublisher events) {
        this.events = events;
    }

    public LearningSessionResult changed(LearningSessionResult result) {
        publish(result.session().sessionId(), result.session(), result.item());
        return result;
    }

    public TutorTurnResult changed(TutorTurnResult result) {
        publish(result.session().sessionId(), result.session(), result.input(), result.reply());
        return result;
    }

    /** 학생 메시지만 저장해 세션 상태는 바뀌지 않은 변경. */
    public ConversationMessage messageSaved(UUID sessionId, ConversationMessage message) {
        publish(sessionId, null, message);
        return message;
    }

    public void deleted(UUID sessionId) {
        requireTransaction();
        events.publishEvent(new LearningSessionChanged(sessionId, null, List.of(), true));
    }

    private void publish(UUID sessionId, LearningSession session, ConversationMessage... messages) {
        requireTransaction();
        var saved = Arrays.stream(messages)
            .filter(Objects::nonNull)
            .filter(message -> message.messageId() != null)
            .toList();
        events.publishEvent(new LearningSessionChanged(sessionId, session, saved, false));
    }

    // 트랜잭션 밖에서 발행하면 커밋 후 전달 리스너가 알림을 조용히 버리므로 호출 위치 실수를 바로 드러낸다.
    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Session changes must be published inside the changing transaction");
        }
    }
}
