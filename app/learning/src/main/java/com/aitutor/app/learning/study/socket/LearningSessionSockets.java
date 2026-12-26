package com.aitutor.app.learning.study.socket;

import com.aitutor.app.learning.parent.session.application.ParentSessionService;
import com.aitutor.app.learning.study.application.LearningOrchestrator;
import com.aitutor.app.learning.study.application.LearningSessionChanged;
import com.aitutor.app.learning.study.web.response.ConversationMessageResponse;
import com.aitutor.app.learning.study.web.response.LearningSessionResponse;
import com.aitutor.context.account.AccessTokenClaims;
import com.aitutor.context.account.AccessTokenPort;
import com.aitutor.context.account.AccessTokens;
import com.aitutor.context.account.AccountException;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.learning.LearningException;
import jakarta.websocket.CloseReason;
import jakarta.websocket.CloseReason.CloseCode;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpointConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LearningSessionSockets {
    private static final System.Logger LOG = System.getLogger(LearningSessionSockets.class.getName());
    private static final long ACCESS_CHECK_INTERVAL_MILLIS = 5_000;
    private static final long AUTHENTICATION_TIMEOUT_MILLIS = 5_000;
    private static final long SEND_TIMEOUT_MILLIS = 5_000;
    private static final int MAX_TEXT_MESSAGE_BUFFER_SIZE = 4_096;
    private static final int MAX_PENDING_MESSAGES_PER_CONNECTION = 64;
    private static final CloseCode UNAUTHORIZED = () -> 4401;
    private static final CloseCode NOT_FOUND = () -> 4404;
    private final Set<Connection> connections = ConcurrentHashMap.newKeySet();
    private final AccessTokenPort tokenPort;
    private final AccessTokens tokens;
    private final LearningOrchestrator learning;
    private final ParentSessionService parentSessions;
    private final JsonMapper json;

    LearningSessionSockets(AccessTokenPort tokenPort, AccessTokens tokens, LearningOrchestrator learning,
                           ParentSessionService parentSessions, JsonMapper json) {
        this.tokenPort = tokenPort;
        this.tokens = tokens;
        this.learning = learning;
        this.parentSessions = parentSessions;
        this.json = json;
    }

    /** 학생 본인의 세션 구독. 경로에 {@code sessionId}가 있어야 한다. */
    public ServerEndpointConfig studentEndpoint(String path) {
        return endpoint(path, false);
    }

    /** 부모의 세션 열람 구독. 경로에 {@code studentId}와 {@code sessionId}가 있어야 한다. */
    public ServerEndpointConfig parentEndpoint(String path) {
        return endpoint(path, true);
    }

    private ServerEndpointConfig endpoint(String path, boolean parent) {
        return ServerEndpointConfig.Builder.create(Connection.class, path)
            .configurator(new ServerEndpointConfig.Configurator() {
                @Override
                public <T> T getEndpointInstance(Class<T> endpointClass) {
                    return endpointClass.cast(new Connection(parent));
                }
            }).build();
    }

    /** 커밋된 변경만 전달한다. 롤백된 트랜잭션에서 요청한 알림은 여기까지 오지 않는다. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void broadcast(LearningSessionChanged change) {
        var payload = json.writeValueAsString(new Update("changed", change.sessionId(),
            change.session() == null ? null : LearningSessionResponse.from(change.session()),
            change.messages().stream().map(ConversationMessageResponse::from).toList()));
        for (var connection : connections) {
            if (!change.sessionId().equals(connection.sessionId) || connection.claims == null) {
                continue;
            }
            if (change.deleted()) {
                connection.close(NOT_FOUND);
            } else if (connection.verifyAccess()) {
                connection.send(payload);
            }
        }
    }

    @Scheduled(fixedDelay = ACCESS_CHECK_INTERVAL_MILLIS)
    void checkAccess() {
        connections.forEach(Connection::verifyAccess);
    }

    private record Update(String type, UUID sessionId, LearningSessionResponse learningSession,
                          List<ConversationMessageResponse> messages) { }

    private record SubjectStatus(boolean enabled, boolean permitted) { }

    private final class Connection extends Endpoint {
        private final ArrayDeque<String> outgoing = new ArrayDeque<>();
        private final boolean parent;
        private Session socket;
        private UUID studentId;
        private UUID sessionId;
        private volatile AccessTokenClaims claims;
        private SubjectStatus subjectStatus;
        private boolean sending;
        private boolean closed;

        Connection(boolean parent) {
            this.parent = parent;
        }

        @Override
        public void onOpen(Session socket, EndpointConfig config) {
            this.socket = socket;
            socket.setMaxIdleTimeout(AUTHENTICATION_TIMEOUT_MILLIS);
            socket.setMaxTextMessageBufferSize(MAX_TEXT_MESSAGE_BUFFER_SIZE);
            socket.getAsyncRemote().setSendTimeout(SEND_TIMEOUT_MILLIS);
            try {
                sessionId = UUID.fromString(socket.getPathParameters().get("sessionId"));
                if (parent) {
                    studentId = UUID.fromString(socket.getPathParameters().get("studentId"));
                }
            } catch (IllegalArgumentException exception) {
                close(NOT_FOUND);
                return;
            }
            socket.addMessageHandler(String.class, this::authenticate);
            socket.addMessageHandler(ByteBuffer.class, ignored -> close(CloseCodes.CANNOT_ACCEPT));
        }

        private synchronized void authenticate(String token) {
            if (closed) {
                return;
            }
            if (claims != null) {
                close(CloseCodes.VIOLATED_POLICY);
                return;
            }
            try {
                var authenticated = tokenPort.verify(token).orElse(null);
                if (authenticated == null) {
                    close(UNAUTHORIZED);
                    return;
                }
                if (!verifyAccess(authenticated)) {
                    return;
                }
                socket.setMaxIdleTimeout(0);
                claims = authenticated;
                connections.add(this);
                send(json.writeValueAsString(new Update("subscribed", sessionId, null, List.of())));
            } catch (LearningException | AccountException exception) {
                close(NOT_FOUND);
            } catch (RuntimeException exception) {
                accessCheckFailed(exception);
            }
        }

        private boolean verifyAccess() {
            return verifyAccess(claims);
        }

        private synchronized boolean verifyAccess(AccessTokenClaims token) {
            try {
                var profile = tokens.subscriptionProfile(token);
                if (profile.isEmpty()) {
                    close(UNAUTHORIZED);
                    return false;
                }
                if (profile.get().role() != (parent ? AccountRole.PARENT : AccountRole.STUDENT)) {
                    close(NOT_FOUND);
                    return false;
                }
                // 부모 구독은 학생 연결이 끊기면 여기서 닫힌다. 세션 완료로는 닫지 않는다.
                var session = parent
                    ? parentSessions.verifySessionAccess(profile.get().accountId(), studentId, sessionId)
                    : learning.verifySessionAccess(profile.get().accountId(), sessionId);
                observeSubjectStatus(new SubjectStatus(session.subjectEnabled(), session.subjectPermitted()));
                return true;
            } catch (LearningException | AccountException exception) {
                close(NOT_FOUND);
            } catch (RuntimeException exception) {
                accessCheckFailed(exception);
            }
            return false;
        }

        private void observeSubjectStatus(SubjectStatus current) {
            boolean changed = subjectStatus != null && !subjectStatus.equals(current);
            subjectStatus = current;
            if (changed) {
                send(json.writeValueAsString(new Update("changed", sessionId, null, List.of())));
            }
        }

        private void accessCheckFailed(RuntimeException exception) {
            LOG.log(System.Logger.Level.WARNING, "Could not check WebSocket subscription access", exception);
            close(CloseCodes.TRY_AGAIN_LATER);
        }

        private synchronized void send(String payload) {
            if (closed) {
                return;
            }
            if (outgoing.size() >= MAX_PENDING_MESSAGES_PER_CONNECTION) {
                close(CloseCodes.TRY_AGAIN_LATER);
                return;
            }
            outgoing.addLast(payload);
            sendNext();
        }

        private void sendNext() {
            if (sending || outgoing.isEmpty() || closed) {
                return;
            }
            sending = true;
            try {
                socket.getAsyncRemote().sendText(outgoing.removeFirst(), result -> sendCompleted(result.isOK()));
            } catch (RuntimeException exception) {
                close(CloseCodes.TRY_AGAIN_LATER);
            }
        }

        private synchronized void sendCompleted(boolean success) {
            sending = false;
            if (success) {
                sendNext();
            } else {
                close(CloseCodes.TRY_AGAIN_LATER);
            }
        }

        @Override
        public synchronized void onClose(Session socket, CloseReason reason) {
            closed = true;
            outgoing.clear();
            connections.remove(this);
        }

        @Override
        public void onError(Session socket, Throwable error) {
            close(CloseCodes.UNEXPECTED_CONDITION);
        }

        private synchronized void close(CloseCode code) {
            if (closed) {
                return;
            }
            onClose(socket, null);
            try {
                socket.close(new CloseReason(code, ""));
            } catch (IOException | IllegalStateException ignored) {
                // The peer may already have disconnected.
            }
        }
    }
}
