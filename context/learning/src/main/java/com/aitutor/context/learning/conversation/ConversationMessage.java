package com.aitutor.context.learning.conversation;

import com.aitutor.context.learning.session.LearningSession;

public record ConversationMessage(Long messageId, Role role, String content, Long problemId,
                                  LearningSession.State problemState, boolean hasImage) {
    public static final int MAX_CONTENT_LENGTH = 4_000;

    public ConversationMessage(Long messageId, Role role, String content) {
        this(messageId, role, content, null, null, false);
    }

    public ConversationMessage(Role role, String content) {
        this(null, role, content);
    }

    /** {@code PARENT}는 부모가 보낸 메시지다. 타임라인에만 표시하고 AI 문맥과 답변 대상에서는 제외한다. */
    public enum Role { STUDENT, TUTOR, PARENT }
}
