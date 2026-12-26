package com.aitutor.app.learning.error;

import com.aitutor.context.learning.LearningException;
import org.junit.jupiter.api.Test;

import java.net.http.HttpTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class LearningExceptionHandlerTest {
    @Test
    void describesAiFailuresWithoutTheirMessages() {
        var cause = new IllegalStateException("학생 입력 30 / 5", new HttpTimeoutException("sk-secret"));
        var failure = new LearningException(LearningException.Kind.AI_RESPONSE_FAILED, "실패", cause);

        assertThat(LearningExceptionHandler.describeCause(failure))
            .startsWith("java.lang.IllegalStateException < java.net.http.HttpTimeoutException at ")
            .contains("LearningExceptionHandlerTest")
            .doesNotContain("학생 입력", "sk-secret");
        assertThat(LearningExceptionHandler.describeCause(
            new LearningException(LearningException.Kind.AI_RESPONSE_FAILED, "비어 있음"))).isEqualTo("empty response");
    }
}
