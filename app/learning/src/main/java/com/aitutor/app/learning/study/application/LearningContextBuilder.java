package com.aitutor.app.learning.study.application;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.tutor.TutorContext;

import java.util.List;

final class LearningContextBuilder {
    TutorContext build(
        Problem problem, List<ConversationMessage> conversationMessages, String input, String guidance,
        int hintsAlreadyGiven, ProblemImageStoragePort.Image problemImage, StudentSchooling studentSchooling) {
        return new TutorContext(problem.statement(), conversationMessages, input, guidance, hintsAlreadyGiven,
            problemImage, studentSchooling);
    }
}
