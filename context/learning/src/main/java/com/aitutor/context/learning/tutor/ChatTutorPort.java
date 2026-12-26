package com.aitutor.context.learning.tutor;

import com.aitutor.context.learning.session.LearningSession;

public interface ChatTutorPort {
    enum Intent {
        PROBLEM, SELECT_PROBLEM, CONFIRM, ATTEMPT, FOLLOW_UP, HINT, END_PROBLEM, OFF_TOPIC, UNCLEAR
    }

    Intent classify(LearningSession.State sessionState, TutorContext context);

    String answerQuestion(TutorContext context);
}
