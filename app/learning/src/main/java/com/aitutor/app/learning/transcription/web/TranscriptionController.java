package com.aitutor.app.learning.transcription.web;

import com.aitutor.app.learning.transcription.application.SpeechTranscriptionService;
import com.aitutor.app.learning.transcription.web.response.TranscriptionResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;

@RestController
public class TranscriptionController {
    private final SpeechTranscriptionService transcriptions;

    TranscriptionController(SpeechTranscriptionService transcriptions) {
        this.transcriptions = transcriptions;
    }

    @PostMapping(path = "/api/learning/sessions/{sessionId}/transcriptions",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<TranscriptionResponse> transcribe(
        Principal principal, @PathVariable UUID sessionId, @RequestParam("audio") MultipartFile audio)
        throws IOException {
        String messageText = transcriptions.transcribe(UUID.fromString(principal.getName()), sessionId,
            audio.getOriginalFilename(), audio.getBytes());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(new TranscriptionResponse(messageText));
    }
}
