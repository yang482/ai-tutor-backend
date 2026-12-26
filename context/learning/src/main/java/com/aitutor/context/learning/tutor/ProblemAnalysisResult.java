package com.aitutor.context.learning.tutor;

public sealed interface ProblemAnalysisResult {
    record Read(String statement) implements ProblemAnalysisResult {
        public Read {
            statement = statement.strip();
            if (statement.isEmpty()) {
                throw new IllegalArgumentException("A successful problem analysis requires a statement");
            }
        }
    }

    enum Failure implements ProblemAnalysisResult { UNREADABLE, EMPTY_RESPONSE }
}
