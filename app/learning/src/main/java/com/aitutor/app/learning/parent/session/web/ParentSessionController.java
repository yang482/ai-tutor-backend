package com.aitutor.app.learning.parent.session.web;

import com.aitutor.app.learning.parent.session.application.ParentSessionService;
import com.aitutor.app.learning.study.web.response.ConversationMessageResponse;
import com.aitutor.app.learning.study.web.response.LearningSessionDetailResponse;
import com.aitutor.app.learning.study.web.response.LearningSessionResponse;
import com.aitutor.app.learning.study.web.response.ProblemHintResponse;
import com.aitutor.context.learning.conversation.ConversationMessage;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/** 부모가 연결된 학생의 학습 내역을 읽고 진행 중 세션에 메시지를 보낸다. 응답 형식은 학생 학습 API와 같다. */
@RestController
@RequestMapping("/api/parent/students/{studentId}/sessions")
public class ParentSessionController {
    private final ParentSessionService sessions;

    ParentSessionController(ParentSessionService sessions) {
        this.sessions = sessions;
    }

    @GetMapping
    List<LearningSessionResponse> sessions(Principal principal, @PathVariable UUID studentId,
        @RequestParam(defaultValue = "active") String scope, @RequestParam(defaultValue = "0") int offset,
        @RequestParam(defaultValue = "50") int limit) {
        if (!scope.equals("active") && !scope.equals("all")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scope는 active 또는 all이어야 합니다.");
        }
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset은 0 이상, limit은 1~100이어야 합니다.");
        }
        return sessions.sessions(parentId(principal), studentId, scope.equals("all"), offset, limit).stream()
            .map(LearningSessionResponse::from)
            .toList();
    }

    @GetMapping("/{sessionId}")
    LearningSessionDetailResponse get(Principal principal, @PathVariable UUID studentId,
                                      @PathVariable UUID sessionId) {
        return LearningSessionDetailResponse.from(sessions.get(parentId(principal), studentId, sessionId));
    }

    @GetMapping("/{sessionId}/history")
    List<ConversationMessageResponse> history(Principal principal, @PathVariable UUID studentId,
        @PathVariable UUID sessionId, @RequestParam(defaultValue = "0") long offset,
        @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "false") boolean latest,
        @RequestParam(required = false) Long beforeMessageId) {
        if (offset < 0 || limit < 1 || limit > 100 || (beforeMessageId != null && beforeMessageId < 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset은 0 이상, limit은 1~100이어야 합니다.");
        }
        UUID parentId = parentId(principal);
        var messages = beforeMessageId != null
            ? sessions.historyBefore(parentId, studentId, sessionId, beforeMessageId, limit)
            : latest
                ? sessions.historyFromLatest(parentId, studentId, sessionId, offset, limit)
                : sessions.history(parentId, studentId, sessionId, offset, limit);
        return messages.stream().map(ConversationMessageResponse::from).toList();
    }

    @GetMapping("/{sessionId}/problems/{problemId}/image")
    ResponseEntity<byte[]> problemImage(Principal principal, @PathVariable UUID studentId,
                                        @PathVariable UUID sessionId, @PathVariable long problemId) {
        var image = sessions.image(parentId(principal), studentId, sessionId, problemId);
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.asMediaType(image.mediaType()))
            .body(image.bytes());
    }

    @GetMapping("/{sessionId}/problems/{problemId}/hints")
    List<ProblemHintResponse> problemHints(Principal principal, @PathVariable UUID studentId,
                                           @PathVariable UUID sessionId, @PathVariable long problemId) {
        return sessions.problemHints(parentId(principal), studentId, sessionId, problemId).stream()
            .map(ProblemHintResponse::from)
            .toList();
    }

    @PostMapping("/{sessionId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    ConversationMessageResponse sendMessage(Principal principal, @PathVariable UUID studentId,
                                            @PathVariable UUID sessionId, @RequestBody SendParentMessageRequest request) {
        String text = request.messageText() == null ? "" : request.messageText().strip();
        if (text.isEmpty() || text.length() > ConversationMessage.MAX_CONTENT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "텍스트 길이를 확인해 주세요.");
        }
        return ConversationMessageResponse.from(sessions.sendMessage(parentId(principal), studentId, sessionId, text));
    }

    record SendParentMessageRequest(String messageText) { }

    private static UUID parentId(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
