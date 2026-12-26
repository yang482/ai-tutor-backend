package com.aitutor.app.learning.study.web;

import com.aitutor.app.learning.study.application.LearningOrchestrator;
import com.aitutor.app.learning.study.web.request.CreateSessionRequest;
import com.aitutor.app.learning.study.web.request.MarkReadRequest;
import com.aitutor.app.learning.study.web.request.RenameSessionRequest;
import com.aitutor.app.learning.study.web.request.SendMessageRequest;
import com.aitutor.app.learning.study.web.response.ConversationMessageResponse;
import com.aitutor.app.learning.study.web.response.LearningSessionDetailResponse;
import com.aitutor.app.learning.study.web.response.LearningSessionResponse;
import com.aitutor.app.learning.study.web.response.TutorTurnResponse;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.session.LearningSession;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/learning/sessions")
public class LearningController {
    private final LearningOrchestrator learning;

    public LearningController(LearningOrchestrator learning) {
        this.learning = learning;
    }

    @GetMapping
    public List<LearningSessionResponse> sessions(
        @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "50") int limit,
        Principal principal) {
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset은 0 이상, limit은 1~100이어야 합니다.");
        }
        return learning.sessions(ownerId(principal), offset, limit).stream()
            .map(LearningSessionResponse::from)
            .toList();
    }

    @PostMapping
    public ResponseEntity<LearningSessionDetailResponse> create(
        @RequestBody(required = false) CreateSessionRequest createSessionRequest, Principal principal) {
        String code = createSessionRequest == null ? null : createSessionRequest.subjectCode();
        if (code == null || code.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "과목을 선택해 주세요.");
        }
        var learningSessionDetailResponse = LearningSessionDetailResponse.from(
            learning.create(code, ownerId(principal)));
        return ResponseEntity.created(URI.create(
            "/api/learning/sessions/" + learningSessionDetailResponse.learningSession().sessionId()))
            .body(learningSessionDetailResponse);
    }

    @GetMapping("/{sessionId}")
    public LearningSessionDetailResponse get(Principal principal, @PathVariable UUID sessionId) {
        return LearningSessionDetailResponse.from(learning.get(ownerId(principal), sessionId));
    }

    @PatchMapping("/{sessionId}")
    public LearningSessionDetailResponse rename(Principal principal, @PathVariable UUID sessionId,
        @RequestBody RenameSessionRequest renameSessionRequest) {
        String title = renameSessionRequest.sessionTitle() == null ? "" : renameSessionRequest.sessionTitle().strip();
        if (title.isEmpty() || title.codePointCount(0, title.length()) > LearningSession.MAX_TITLE_CODE_POINTS
            || title.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "제목을 1~%d자로 입력해 주세요.".formatted(LearningSession.MAX_TITLE_CODE_POINTS));
        }
        return LearningSessionDetailResponse.from(learning.rename(ownerId(principal), sessionId, title));
    }

    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable UUID sessionId) {
        learning.delete(ownerId(principal), sessionId);
    }

    @PutMapping("/{sessionId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Principal principal, @PathVariable UUID sessionId,
        @RequestBody MarkReadRequest markReadRequest) {
        if (markReadRequest.messageId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "읽은 메시지를 지정해 주세요.");
        }
        learning.markRead(ownerId(principal), sessionId, markReadRequest.messageId());
    }

    @PostMapping(path = "/{sessionId}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public LearningSessionDetailResponse upload(Principal principal, @PathVariable UUID sessionId,
        @RequestParam("photo") MultipartFile photo) throws IOException {
        if (photo.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사진을 첨부해 주세요.");
        }
        return LearningSessionDetailResponse.from(learning.upload(ownerId(principal), sessionId, photo.getBytes()));
    }

    @PostMapping("/{sessionId}/messages/student")
    public ConversationMessageResponse storeMessage(Principal principal, @PathVariable UUID sessionId,
                                                     @RequestBody SendMessageRequest request) {
        return ConversationMessageResponse.from(learning.storeMessage(ownerId(principal), sessionId,
            text(request.messageText(), ConversationMessage.MAX_CONTENT_LENGTH)));
    }

    @PostMapping("/{sessionId}/messages/{messageId}/reply")
    public TutorTurnResponse replyToMessage(Principal principal, @PathVariable UUID sessionId,
        @PathVariable long messageId) {
        return TutorTurnResponse.from(learning.replyToMessage(ownerId(principal), sessionId, messageId));
    }

    @GetMapping("/{sessionId}/problems/{problemId}/image")
    public ResponseEntity<byte[]> problemImage(Principal principal, @PathVariable UUID sessionId,
        @PathVariable long problemId) {
        var image = learning.image(ownerId(principal), sessionId, problemId);
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.asMediaType(image.mediaType()))
            .body(image.bytes());
    }

    @GetMapping("/{sessionId}/history")
    public List<ConversationMessageResponse> history(Principal principal, @PathVariable UUID sessionId,
        @RequestParam(defaultValue = "0") long offset, @RequestParam(defaultValue = "50") int limit,
        @RequestParam(defaultValue = "false") boolean latest,
        @RequestParam(required = false) Long beforeMessageId) {
        if (offset < 0 || limit < 1 || limit > 100 || (beforeMessageId != null && beforeMessageId < 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset은 0 이상, limit은 1~100이어야 합니다.");
        }
        var conversationMessages = beforeMessageId != null
            ? learning.historyBefore(ownerId(principal), sessionId, beforeMessageId, limit)
            : latest
                ? learning.historyFromLatest(ownerId(principal), sessionId, offset, limit)
                : learning.history(ownerId(principal), sessionId, offset, limit);
        return conversationMessages.stream()
            .map(ConversationMessageResponse::from)
            .toList();
    }

    private UUID ownerId(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    private String text(String text, int maxLength) {
        if (text == null || text.isBlank() || text.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "텍스트 길이를 확인해 주세요.");
        }
        return text.strip();
    }
}
