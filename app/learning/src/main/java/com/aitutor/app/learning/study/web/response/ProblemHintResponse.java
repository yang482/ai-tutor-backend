package com.aitutor.app.learning.study.web.response;

import com.aitutor.context.learning.problem.ProblemHint;

public record ProblemHintResponse(int hintNumber, String content) {
    public static ProblemHintResponse from(ProblemHint problemHint) {
        return new ProblemHintResponse(problemHint.hintNumber(), problemHint.content());
    }
}
