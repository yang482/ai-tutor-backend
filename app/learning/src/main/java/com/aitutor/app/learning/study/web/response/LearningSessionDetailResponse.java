package com.aitutor.app.learning.study.web.response;

import com.aitutor.context.learning.session.LearningSessionResult;

public record LearningSessionDetailResponse(LearningSessionResponse learningSession, ProblemResponse problem,
                                            ConversationMessageResponse item) {
    public static LearningSessionDetailResponse from(LearningSessionResult learningSessionResult) {
        return new LearningSessionDetailResponse(LearningSessionResponse.from(learningSessionResult.session()),
            learningSessionResult.problem() == null ? null : ProblemResponse.from(learningSessionResult.problem()),
            learningSessionResult.item() == null
                ? null : ConversationMessageResponse.from(learningSessionResult.item()));
    }
}
