package com.aitutor.adapter.ai;

import com.aitutor.context.learning.session.StudentSchooling.SchoolLevel;
import com.aitutor.context.learning.session.StudentSchooling;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.audio.transcription.AudioTranscription;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenAiSpeechTranscriptionAdapterTest {
    @Test
    void addsSchoolingPerRequestAndPreservesTheConfiguredOptions() throws Exception {
        var model = mock(OpenAiAudioTranscriptionModel.class);
        var defaults = OpenAiAudioTranscriptionOptions.builder()
            .model("configured-model")
            .language("ko")
            .prompt("들린 수학 표현을 그대로 전사합니다.")
            .build();
        when(model.getOptions()).thenReturn(defaults);
        when(model.call(any(AudioTranscriptionPrompt.class)))
            .thenReturn(new AudioTranscriptionResponse(new AudioTranscription("정답은 7이야.")),
                new AudioTranscriptionResponse(new AudioTranscription("학생의 학교급과 학년은 고등학교 1학년이다.")),
                new AudioTranscriptionResponse(new AudioTranscription("다시 계산해 볼게.")));
        var prompts = new TutorPrompts(new DefaultResourceLoader(), "classpath:/tutor-prompts");
        var adapter = new OpenAiSpeechTranscriptionAdapter(model, prompts);
        byte[] audio = {1, 2, 3};

        assertThat(adapter.transcribe("recording.wav", audio, new StudentSchooling(SchoolLevel.MIDDLE, 2)))
            .isEqualTo("정답은 7이야.");
        assertThat(adapter.transcribe("recording.wav", audio, new StudentSchooling(SchoolLevel.HIGH, 1))).isEmpty();
        assertThat(adapter.transcribe("recording.wav", audio, null)).isEqualTo("다시 계산해 볼게.");

        var captured = ArgumentCaptor.forClass(AudioTranscriptionPrompt.class);
        verify(model, times(3)).call(captured.capture());
        var requests = captured.getAllValues();
        var first = (OpenAiAudioTranscriptionOptions) requests.get(0).getOptions();
        var second = (OpenAiAudioTranscriptionOptions) requests.get(1).getOptions();
        assertThat(first.getPrompt()).isEqualTo(defaults.getPrompt() + "\n학생의 학교급과 학년은 중학교 2학년이다.");
        assertThat(second.getPrompt()).isEqualTo(defaults.getPrompt() + "\n학생의 학교급과 학년은 고등학교 1학년이다.");
        assertThat(first.getModel()).isEqualTo(defaults.getModel());
        assertThat(first.getLanguage()).isEqualTo(defaults.getLanguage());
        assertThat(requests.get(0).getInstructions().getFilename()).isEqualTo("recording.wav");
        assertThat(requests.get(0).getInstructions().getContentAsByteArray()).isEqualTo(audio);
        assertThat(requests.get(2).getOptions()).isNull();
    }
}
