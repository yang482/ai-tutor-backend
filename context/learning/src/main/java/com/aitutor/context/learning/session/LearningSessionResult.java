package com.aitutor.context.learning.session;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;

public record LearningSessionResult(LearningSession session, Problem problem, ConversationMessage item) {
    public LearningSessionResult(LearningSession session, Problem problem) {
        this(session, problem, null);
    }
}
