package com.aitutor.context.learning.tutor;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;

public record TutorTurnResult(LearningSession session, ConversationMessage input, ConversationMessage reply) { }
