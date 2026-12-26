package com.aitutor.app.learning.transcription.application;

import com.aitutor.app.learning.study.application.LearningOrchestrator;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.speech.SpeechTranscriptionPort;
import com.aitutor.context.learning.speech.SpokenArithmetic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static com.aitutor.app.learning.transcription.application.TranscriptionException.Kind.EMPTY_AUDIO;
import static com.aitutor.app.learning.transcription.application.TranscriptionException.Kind.TOO_LONG;
import static com.aitutor.app.learning.transcription.application.TranscriptionException.Kind.UNAVAILABLE;
import static com.aitutor.app.learning.transcription.application.TranscriptionException.Kind.UNRECOGNIZED;
import static com.aitutor.app.learning.transcription.application.TranscriptionException.Kind.UNSUPPORTED_FORMAT;

/** 학생 녹음을 채팅 입력 문장으로 바꾼다. 전사 구현이 없는 환경에서는 사용할 수 없다고 알린다. */
@Service
public class SpeechTranscriptionService {
    private static final Set<String> AUDIO_EXTENSIONS = Set.of("wav", "webm", "m4a", "mp4", "mp3", "ogg", "flac");

    private final LearningOrchestrator learning;
    private final ObjectProvider<SpeechTranscriptionPort> speechTranscription;

    SpeechTranscriptionService(LearningOrchestrator learning,
                               ObjectProvider<SpeechTranscriptionPort> speechTranscription) {
        this.learning = learning;
        this.speechTranscription = speechTranscription;
    }

    public String transcribe(UUID ownerId, UUID sessionId, String filename, byte[] audio) {
        var studentSchooling = learning.studentSchoolingForSession(ownerId, sessionId).orElse(null);
        if (audio.length == 0) {
            throw new TranscriptionException(EMPTY_AUDIO, "녹음 파일을 첨부해 주세요.");
        }
        int extensionStart = filename == null ? -1 : filename.lastIndexOf('.');
        String extension = extensionStart < 0 ? "" : filename.substring(extensionStart + 1).toLowerCase(Locale.ROOT);
        if (!AUDIO_EXTENSIONS.contains(extension)) {
            throw new TranscriptionException(UNSUPPORTED_FORMAT, "지원하는 녹음 파일 형식을 사용해 주세요.");
        }

        var transcription = speechTranscription.getIfAvailable();
        if (transcription == null) {
            throw new TranscriptionException(UNAVAILABLE, "음성 인식을 사용할 수 없습니다.");
        }
        String messageText = transcription.transcribe("recording." + extension, audio, studentSchooling);
        if (messageText == null || messageText.isBlank()) {
            throw new TranscriptionException(UNRECOGNIZED, "음성을 인식하지 못했습니다.");
        }
        messageText = SpokenArithmetic.normalize(messageText.strip());
        if (messageText.length() > ConversationMessage.MAX_CONTENT_LENGTH) {
            throw new TranscriptionException(TOO_LONG, "인식된 텍스트가 너무 깁니다. 짧게 녹음해 주세요.");
        }
        return messageText;
    }
}
