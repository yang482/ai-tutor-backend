package com.aitutor.context.learning.session;


import static com.aitutor.context.learning.session.LearningSession.State.COMPLETED;
import static com.aitutor.context.learning.session.LearningSession.State.REVIEWING_PROBLEM;
import static com.aitutor.context.learning.session.LearningSession.State.SOLVING;

public final class LearningStateMachine {
    public LearningSession.State next(LearningSession.State sessionState, LearningEvent learningEvent) {
        return switch (learningEvent) {
            case PHOTO_READ -> REVIEWING_PROBLEM;
            case TEXT_SUBMITTED -> SOLVING;
            case PROBLEM_CONFIRMED -> {
                if (sessionState != REVIEWING_PROBLEM) throw conflict();
                yield SOLVING;
            }
            case ATTEMPT, HINT, FINISH -> {
                if (sessionState != SOLVING) throw conflict();
                yield learningEvent == LearningEvent.FINISH ? COMPLETED : SOLVING;
            }
        };
    }

    private IllegalStateException conflict() {
        return new IllegalStateException("현재 학습 단계에서 이 작업을 할 수 없습니다.");
    }
}
