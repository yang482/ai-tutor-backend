package com.aitutor.context.learning.tutor;

import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import com.aitutor.context.learning.session.StudentSchooling;

import java.util.List;

public record TutorContext(
    String problem,
    List<ConversationMessage> history,
    String input,
    String guidance,
    int hintsAlreadyGiven,
    ProblemImageStoragePort.Image problemImage,
    StudentSchooling studentSchooling
) {
    public TutorContext(String problem, List<ConversationMessage> history, String input, String guidance,
                        int hintsAlreadyGiven) {
        this(problem, history, input, guidance, hintsAlreadyGiven, null, null);
    }

    public TutorContext {
        history = List.copyOf(history);
    }
}
