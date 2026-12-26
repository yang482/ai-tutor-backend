package com.aitutor.app.learning.transcription.application;

import com.aitutor.app.learning.study.application.LearningOrchestrator;
import com.aitutor.context.learning.speech.SpeechTranscriptionPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpeechTranscriptionServiceTest {
    @Test
    void reportsUnavailableWhenNoTranscriptionImplementationIsRegistered() {
        var learning = mock(LearningOrchestrator.class);
        var ownerId = UUID.randomUUID();
        var sessionId = UUID.randomUUID();
        when(learning.studentSchoolingForSession(ownerId, sessionId)).thenReturn(Optional.empty());
        var service = new SpeechTranscriptionService(learning,
            new StaticListableBeanFactory().getBeanProvider(SpeechTranscriptionPort.class));

        assertThatThrownBy(() -> service.transcribe(ownerId, sessionId, "answer.wav", new byte[] {1}))
            .isInstanceOfSatisfying(TranscriptionException.class, failure -> {
                assertThat(failure.kind())
                    .isEqualTo(TranscriptionException.Kind.UNAVAILABLE);
                assertThat(failure).hasMessage("음성 인식을 사용할 수 없습니다.");
            });
    }
}
