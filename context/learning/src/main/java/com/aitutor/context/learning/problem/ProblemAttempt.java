package com.aitutor.context.learning.problem;

import java.util.UUID;

public record ProblemAttempt(UUID sessionId, long problemId, String submission, String feedback) { }
