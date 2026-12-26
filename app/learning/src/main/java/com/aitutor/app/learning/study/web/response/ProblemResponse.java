package com.aitutor.app.learning.study.web.response;

import com.aitutor.context.learning.problem.Problem;

import java.util.UUID;

public record ProblemResponse(Long problemId, UUID sessionId, String statement, String state, int hintCount) {
    public static ProblemResponse from(Problem problem) {
        return new ProblemResponse(problem.problemId(), problem.sessionId(), problem.statement(),
            problem.state().name(), problem.hintCount());
    }
}
