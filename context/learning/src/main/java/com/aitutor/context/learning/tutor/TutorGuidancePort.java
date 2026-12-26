package com.aitutor.context.learning.tutor;

public interface TutorGuidancePort {
    String subjectScope(String subject);

    String firstHint();

    String hint(int hintsAlreadyGiven);

    String attempt();
}
