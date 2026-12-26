package com.aitutor.app.learning.study.web.response;

import com.aitutor.context.learning.session.LearningSession;

import java.time.Instant;
import java.util.UUID;

public record LearningSessionResponse(UUID sessionId, String state, int hintCount, String subjectCode,
                                      String subjectName, String title, boolean subjectEnabled,
                                      boolean subjectPermitted, Instant lastActivityAt,
                                      int unreadParentMessages) {
    public static LearningSessionResponse from(LearningSession learningSession) {
        return new LearningSessionResponse(learningSession.sessionId(), learningSession.state().name(),
            learningSession.hintCount(), learningSession.subjectCode(), learningSession.subjectName(),
            learningSession.title(), learningSession.subjectEnabled(), learningSession.subjectPermitted(),
            learningSession.lastActivityAt(), learningSession.unreadParentMessages());
    }
}
