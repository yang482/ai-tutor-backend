package com.aitutor.context.learning.problem;

import com.aitutor.context.learning.session.LearningSession;
import java.util.UUID;

public record Problem(Long problemId, UUID sessionId, String statement, LearningSession.State state, int hintCount) {
    public static final int MAX_STATEMENT_LENGTH = 4_000;
}
