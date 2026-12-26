package com.aitutor.adapter.ai;

import com.aitutor.context.learning.LearningException;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.speech.SpeechTranscriptionPort;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.aitutor.context.learning.LearningException.Kind.AI_RESPONSE_FAILED;

@Component
@ConditionalOnProperty(name = "spring.ai.model.audio.transcription", havingValue = "openai")
public class OpenAiSpeechTranscriptionAdapter implements SpeechTranscriptionPort {
    private static final Pattern NON_TEXT = Pattern.compile("[^\\p{L}\\p{N}]");
    private static final int MIN_PROMPT_FRAGMENT_LENGTH = 24;

    private final OpenAiAudioTranscriptionModel model;
    private final TutorPrompts prompts;
    private final String basePrompt;
    private final List<String> promptFragments;

    public OpenAiSpeechTranscriptionAdapter(OpenAiAudioTranscriptionModel model, TutorPrompts prompts) {
        this.model = model;
        this.prompts = prompts;
        this.basePrompt = Objects.toString(model.getOptions().getPrompt(), "");
        this.promptFragments = Arrays.stream(basePrompt.split("[.!?](?:\\s+|$)"))
            .map(OpenAiSpeechTranscriptionAdapter::normalizePromptText)
            .filter(fragment -> fragment.length() >= MIN_PROMPT_FRAGMENT_LENGTH)
            .toList();
    }

    @Override
    public String transcribe(String filename, byte[] audio, StudentSchooling studentSchooling) {
        var resource = new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        try {
            String schoolingInstruction = studentSchooling == null
                ? "" : prompts.studentSchoolingInstruction(studentSchooling);
            var request = new AudioTranscriptionPrompt(resource, requestOptions(schoolingInstruction));
            String transcription = model.call(request).getResult().getOutput();
            if (transcription == null || transcription.isBlank()) {
                return transcription;
            }
            String normalized = normalizePromptText(transcription);
            boolean echoesPrompt = normalized.length() >= MIN_PROMPT_FRAGMENT_LENGTH
                && promptFragments.stream()
                    .anyMatch(fragment -> normalized.contains(fragment) || fragment.contains(normalized));
            boolean echoesSchooling = !schoolingInstruction.isBlank()
                && normalized.equals(normalizePromptText(schoolingInstruction));
            return echoesPrompt || echoesSchooling ? "" : transcription;
        } catch (RuntimeException exception) {
            throw new LearningException(AI_RESPONSE_FAILED, "음성 인식 요청을 처리하지 못했습니다.", exception);
        }
    }

    private OpenAiAudioTranscriptionOptions requestOptions(String schoolingInstruction) {
        if (schoolingInstruction.isBlank()) {
            return null;
        }
        String prompt = basePrompt.isBlank() ? schoolingInstruction : basePrompt + "\n" + schoolingInstruction;
        return OpenAiAudioTranscriptionOptions.builder()
            .from(model.getOptions())
            .prompt(prompt)
            .build();
    }

    private static String normalizePromptText(String value) {
        return NON_TEXT.matcher(value).replaceAll("");
    }
}
