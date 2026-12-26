package com.aitutor.app.learning.study.web.response;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;

public record ConversationMessageResponse(Long messageId, Type type, String role, String content, Long problemId,
                                          LearningSession.State problemState, boolean hasImage) {
    public enum Type { STUDENT_MESSAGE, TUTOR_MESSAGE, PARENT_MESSAGE, PROBLEM }

    public static ConversationMessageResponse from(ConversationMessage message) {
        Type type = message.problemId() != null ? Type.PROBLEM : switch (message.role()) {
            case STUDENT -> Type.STUDENT_MESSAGE;
            case TUTOR -> Type.TUTOR_MESSAGE;
            case PARENT -> Type.PARENT_MESSAGE;
        };
        return new ConversationMessageResponse(message.messageId(), type, message.role().name(), message.content(),
            message.problemId(), message.problemState(), message.hasImage());
    }
}
