package com.aitutor.app.learning.study.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.aitutor.context.learning.tutor.TutorTurnResult;

public record TutorTurnResponse(LearningSessionResponse learningSession, ConversationMessageResponse input,
                                @JsonInclude(JsonInclude.Include.ALWAYS) ConversationMessageResponse reply) {
    public static TutorTurnResponse from(TutorTurnResult tutorTurnResult) {
        var reply = tutorTurnResult.reply();
        return new TutorTurnResponse(LearningSessionResponse.from(tutorTurnResult.session()),
            ConversationMessageResponse.from(tutorTurnResult.input()),
            reply == null ? null : ConversationMessageResponse.from(reply));
    }
}
