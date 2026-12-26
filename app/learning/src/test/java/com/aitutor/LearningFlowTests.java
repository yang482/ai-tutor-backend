package com.aitutor;

import com.jayway.jsonpath.JsonPath;
import com.aitutor.context.learning.tutor.AnswerEvaluatorPort;
import com.aitutor.adapter.image.OpenizeHeifConverter;
import com.aitutor.app.learning.study.application.LearningSessionChanges;
import com.aitutor.context.learning.conversation.ConversationMessage;
import com.aitutor.context.learning.problem.Problem;
import com.aitutor.context.learning.problem.ProblemHint;
import com.aitutor.context.learning.session.LearningRepository;
import com.aitutor.context.learning.session.StudentSchooling.SchoolLevel;
import com.aitutor.context.learning.session.StudentSchooling;
import com.aitutor.context.learning.speech.SpeechTranscriptionPort;
import com.aitutor.context.learning.tutor.ChatTutorPort.Intent;
import com.aitutor.context.learning.tutor.ChatTutorPort;
import com.aitutor.context.learning.tutor.HintGeneratorPort;
import com.aitutor.context.learning.tutor.ProblemAnalysisResult;
import com.aitutor.context.learning.tutor.ProblemAnalyzerPort;
import com.aitutor.context.learning.tutor.TutorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ActiveProfiles("test")
@ContextConfiguration(initializers = MigrateTestDatabase.class)
@SpringBootTest(classes = LearningApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
    "spring.datasource.url=jdbc:h2:mem:learning;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "aitutor.auth.jwt-key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "aitutor.web.allowed-origins=http://localhost:5173"
})
class LearningFlowTests {
    /** 형식만 갖춘 가장 짧은 사진. */
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n',
        0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82};
    private static final String MATH_SUBJECT = "{\"subjectCode\":\"math\"}";
    @TempDir
    static Path imageRoot;

    @DynamicPropertySource
    static void imageStorageProperties(DynamicPropertyRegistry properties) {
        properties.add("aitutor.storage.root", () -> imageRoot.toString());
    }

    @LocalServerPort
    int port;

    @Value("${aitutor.auth.csrf-enabled}")
    boolean csrfEnabled;

    @MockitoSpyBean
    ProblemAnalyzerPort problemAnalyzerPort;

    @MockitoSpyBean
    HintGeneratorPort hintGeneratorPort;

    @MockitoBean
    SpeechTranscriptionPort speechTranscriptionPort;

    @Autowired
    ChatTutorPort chatTutorPort;

    @Autowired
    AnswerEvaluatorPort answerEvaluatorPort;

    @MockitoSpyBean
    OpenizeHeifConverter openizeHeifConverter;

    @MockitoSpyBean
    LearningRepository learningRepository;

    @Autowired
    DataSource dataSource;

    @Autowired
    LearningSessionChanges sessionChanges;

    @Autowired
    PlatformTransactionManager transactionManager;

    private static Map<String, String> sharedParentHeaders;
    private static Map<String, String> sharedStudentHeaders;
    private static String sharedStudentId;

    @Test
    void recordsCreationAndUpdatesSessionAuditFields() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        UUID sessionId = UUID.fromString(JsonPath.read(createSessionResponse.body(), "$.learningSession.sessionId"));

        try (var connection = dataSource.getConnection();
             var sessionAuditQuery = connection.prepareStatement("""
                 select created_at, created_by, updated_at, updated_by from learning_session where id = ?
                 """)) {
            sessionAuditQuery.setObject(1, sessionId);
            Instant sessionCreatedAt;
            try (var sessionAuditRow = sessionAuditQuery.executeQuery()) {
                assertThat(sessionAuditRow.next()).isTrue();
                sessionCreatedAt = sessionAuditRow.getTimestamp("created_at").toInstant();
                assertThat(sessionAuditRow.getTimestamp("updated_at").toInstant()).isEqualTo(sessionCreatedAt);
                assertThat(sessionAuditRow.getString("created_by")).isEqualTo(sharedStudentId);
                assertThat(sessionAuditRow.getString("updated_by")).isEqualTo(sharedStudentId);
            }
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}")
                .statusCode()).isEqualTo(200);
            try (var sessionAuditRow = sessionAuditQuery.executeQuery()) {
                assertThat(sessionAuditRow.next()).isTrue();
                assertThat(sessionAuditRow.getTimestamp("created_at").toInstant()).isEqualTo(sessionCreatedAt);
                assertThat(sessionAuditRow.getTimestamp("updated_at").toInstant()).isAfter(sessionCreatedAt);
                assertThat(sessionAuditRow.getString("created_by")).isEqualTo(sharedStudentId);
                assertThat(sessionAuditRow.getString("updated_by")).isEqualTo(sharedStudentId);
            }
        }
    }

    @Test
    void recordsActivityForChatWithoutAStateChangeButNotForReads() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        UUID sessionId = UUID.fromString(JsonPath.read(createSessionResponse.body(), "$.learningSession.sessionId"));
        Instant initialLastActivityAt = lastActivityAt(sessionId);

        assertThat(request("GET", sessionPath, null, "").statusCode()).isEqualTo(200);
        assertThat(request("GET", sessionPath + "/history", null, "").statusCode()).isEqualTo(200);
        assertThat(lastActivityAt(sessionId)).isEqualTo(initialLastActivityAt);

        var sendMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"안녕\"}");
        assertThat(sendMessageResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(sendMessageResponse.body(), "$.learningSession.state"))
            .isEqualTo("AWAITING_QUESTION");
        assertThat(lastActivityAt(sessionId)).isAfter(initialLastActivityAt);
    }

    @Test
    void storesStudentMessageBeforeGeneratingTutorReply() throws Exception {
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = created.headers().firstValue("Location").orElseThrow();
        String statement = "30 / 5?";
        var saved = request("POST", sessionPath + "/messages/student", "application/json",
            "{\"messageText\":\"" + statement + "\"}");
        assertThat(saved.statusCode()).isEqualTo(200);
        Number messageId = JsonPath.read(saved.body(), "$.messageId");

        var beforeReply = request("GET", sessionPath + "/history", null, "");
        assertThat(JsonPath.<List<String>>read(beforeReply.body(), "$[*].content")).containsExactly(statement);
        assertThat(JsonPath.<List<Number>>read(beforeReply.body(), "$[*].messageId")).containsExactly(messageId);

        String replyPath = sessionPath + "/messages/" + messageId + "/reply";
        var replied = request("POST", replyPath, null, "");
        assertThat(replied.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Number>read(replied.body(), "$.input.messageId")).isEqualTo(messageId);
        assertThat(request("POST", replyPath, null, "").statusCode()).isEqualTo(409);

        var afterReply = request("GET", sessionPath + "/history", null, "");
        assertThat(JsonPath.<List<String>>read(afterReply.body(), "$[*].role")).containsExactly("STUDENT", "TUTOR");
    }

    private Instant lastActivityAt(UUID sessionId) throws Exception {
        try (var connection = dataSource.getConnection();
             var sessionActivityQuery = connection.prepareStatement(
                 "select last_activity_at from learning_session where id = ?")) {
            sessionActivityQuery.setObject(1, sessionId);
            try (var sessionActivityRow = sessionActivityQuery.executeQuery()) {
                assertThat(sessionActivityRow.next()).isTrue();
                return sessionActivityRow.getTimestamp(1).toInstant();
            }
        }
    }

    @Test
    void initializesTitleFromFirstProblemAndKeepsItAcrossLaterProblems() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        var firstSubmitProblemResponse = sendMessage(sessionPath,
            "{\"messageText\":\"30 / 5?\\n  식을 쓰세요.\"}");
        assertThat(firstSubmitProblemResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(firstSubmitProblemResponse.body(), "$.learningSession.title"))
            .isEqualTo("30 / 5? 식을 쓰세요.");

        var secondSubmitProblemResponse = sendMessage(sessionPath, "{\"messageText\":\"20 / 4?\"}");
        assertThat(secondSubmitProblemResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(secondSubmitProblemResponse.body(), "$.learningSession.title"))
            .isEqualTo("30 / 5? 식을 쓰세요.");

        var renameSessionResponse = request("PATCH", sessionPath, "application/json", "{\"sessionTitle\":\"새 학습 세션\"}");
        assertThat(renameSessionResponse.statusCode()).isEqualTo(200);
        var thirdSubmitProblemResponse = sendMessage(sessionPath, "{\"messageText\":\"42 / 7?\"}");
        assertThat(thirdSubmitProblemResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(thirdSubmitProblemResponse.body(), "$.learningSession.title"))
            .isEqualTo("새 학습 세션");
    }

    @Test
    void enforcesTheMessageProblemAndTitleLengthBoundaries() throws Exception {
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = created.headers().firstValue("Location").orElseThrow();
        String messageBody = "{\"messageText\":\"%s\"}";
        String titleBody = "{\"sessionTitle\":\"%s\"}";
        String maximumText = "가".repeat(4_000);
        String overlongText = maximumText + "가";

        assertThat(request("POST", sessionPath + "/messages/student", "application/json",
            messageBody.formatted(maximumText)).statusCode()).isEqualTo(200);
        var rejectedMessage = request("POST", sessionPath + "/messages/student", "application/json",
            messageBody.formatted(overlongText));
        assertThat(rejectedMessage.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(rejectedMessage.body(), "$.detail")).isEqualTo("텍스트 길이를 확인해 주세요.");

        String maximumProblem = "가".repeat(3_999) + "?";
        var submitted = sendMessage(sessionPath, messageBody.formatted(maximumProblem));
        assertThat(submitted.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(submitted.body(), "$.learningSession.title")).isEqualTo("가".repeat(100));
        assertThat(JsonPath.<String>read(request("GET", sessionPath, null, "").body(), "$.problem.statement"))
            .isEqualTo(maximumProblem);

        String maximumTitle = "나".repeat(100);
        var renamed = request("PATCH", sessionPath, "application/json", titleBody.formatted(maximumTitle));
        assertThat(renamed.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(renamed.body(), "$.learningSession.title")).isEqualTo(maximumTitle);
        var rejectedTitle = request("PATCH", sessionPath, "application/json", titleBody.formatted(maximumTitle + "나"));
        assertThat(rejectedTitle.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(rejectedTitle.body(), "$.detail")).isEqualTo("제목을 1~100자로 입력해 주세요.");
    }

    @Test
    void bearerAuthenticationIsolatesSessionsAndRecordsTheAuthenticatedOwner() throws Exception {
        String sessionsPath = "/api/learning/sessions";
        assertThat(api("GET", sessionsPath, "", Map.of()).statusCode()).isEqualTo(401);
        String loginId = newLoginId();
        var registerResponse = register(loginId);
        UUID accountId = UUID.fromString(JsonPath.read(registerResponse.body(), "$.studentId"));
        try (var connection = dataSource.getConnection();
             var accountAuditQuery = connection.prepareStatement(
                 "select created_by, updated_by, parent_account_id from user_account where id = ?")) {
            accountAuditQuery.setObject(1, accountId);
            try (var accountAuditRow = accountAuditQuery.executeQuery()) {
                assertThat(accountAuditRow.next()).isTrue();
                UUID parentId = accountAuditRow.getObject("parent_account_id", UUID.class);
                assertThat(parentId).isNotNull().isNotEqualTo(accountId);
                assertThat(accountAuditRow.getString("created_by")).isEqualTo(parentId.toString());
                assertThat(accountAuditRow.getString("updated_by")).isEqualTo(parentId.toString());
            }
        }
        var loginResponse = login(loginId);
        var ownerAuthorizationHeaders = bearer(loginResponse);

        var createSessionResponse = api("POST", sessionsPath, MATH_SUBJECT, ownerAuthorizationHeaders);
        assertThat(createSessionResponse.statusCode()).isEqualTo(201);
        String ownedSessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        String ownedSessionId = JsonPath.read(createSessionResponse.body(), "$.learningSession.sessionId");
        assertThat(JsonPath.<String>read(createSessionResponse.body(), "$.learningSession.title")).isEqualTo("새 학습 세션");
        Instant lastActivityBeforeRenameAt = lastActivityAt(UUID.fromString(ownedSessionId));
        assertThat(api("PATCH", ownedSessionPath, "{\"sessionTitle\":\"  \"}", ownerAuthorizationHeaders).statusCode())
            .isEqualTo(400);
        var renameSessionResponse = api("PATCH", ownedSessionPath, "{\"sessionTitle\":\"  분수 연습  \"}",
            ownerAuthorizationHeaders);
        assertThat(renameSessionResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(renameSessionResponse.body(), "$.learningSession.title")).isEqualTo("분수 연습");
        assertThat(lastActivityAt(UUID.fromString(ownedSessionId))).isEqualTo(lastActivityBeforeRenameAt);
        assertThat(JsonPath.<String>read(api("GET", sessionsPath, "", ownerAuthorizationHeaders).body(), "$[0].title"))
            .isEqualTo("분수 연습");
        var sendMessageResponse = sendMessage(ownedSessionPath, "{\"messageText\":\"30 / 5?\"}",
            ownerAuthorizationHeaders);
        assertThat(sendMessageResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(sendMessageResponse.body(), "$.learningSession.title")).isEqualTo("분수 연습");
        var historyResponse = api("GET", ownedSessionPath + "/history?latest=true&limit=50", "",
            ownerAuthorizationHeaders);
        assertThat(historyResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(historyResponse.body(), "$[*].role"))
            .containsExactly("STUDENT", "TUTOR");
        assertThat(JsonPath.<List<String>>read(historyResponse.body(), "$[*].content"))
            .first().isEqualTo("30 / 5?");
        assertThat(JsonPath.<List<Number>>read(historyResponse.body(), "$[*].messageId"))
            .allSatisfy(messageId -> assertThat(messageId.longValue()).isPositive());

        String otherLoginId = newLoginId();
        register(otherLoginId);
        var otherAccountAuthorizationHeaders = bearer(login(otherLoginId));
        assertThat(api("GET", sessionsPath, "", otherAccountAuthorizationHeaders).body()).isEqualTo("[]");
        assertThat(api("GET", ownedSessionPath, "", otherAccountAuthorizationHeaders).statusCode()).isEqualTo(404);
        assertThat(api("PATCH", ownedSessionPath, "{\"sessionTitle\":\"다른 제목\"}", otherAccountAuthorizationHeaders)
            .statusCode()).isEqualTo(404);
        assertThat(api("GET", ownedSessionPath + "/history", "", otherAccountAuthorizationHeaders).statusCode())
            .isEqualTo(404);
        assertThat(sendMessage(ownedSessionPath, "{\"messageText\":\"30 / 5?\"}",
            otherAccountAuthorizationHeaders).statusCode()).isEqualTo(404);
        assertThat(api("DELETE", ownedSessionPath, "", otherAccountAuthorizationHeaders).statusCode()).isEqualTo(404);
        assertThat(JsonPath.<List<String>>read(api("GET", sessionsPath + "?limit=1", "", ownerAuthorizationHeaders)
            .body(), "$[*].sessionId"))
            .containsExactly(ownedSessionId);
        assertThat(api("GET", sessionsPath + "?offset=1", "", ownerAuthorizationHeaders).body()).isEqualTo("[]");
        assertThat(api("GET", "/api/auth/me", "", ownerAuthorizationHeaders).body()).contains(loginId);

        try (var connection = dataSource.getConnection();
             var sessionOwnerAuditQuery = connection.prepareStatement(
                 "select created_by from learning_session where id = ?")) {
            sessionOwnerAuditQuery.setObject(1, UUID.fromString(ownedSessionId));
            try (var sessionOwnerAuditRow = sessionOwnerAuditQuery.executeQuery()) {
                assertThat(sessionOwnerAuditRow.next()).isTrue();
                assertThat(sessionOwnerAuditRow.getString("created_by")).isEqualTo(accountId.toString());
            }
        }
        assertThat(api("DELETE", ownedSessionPath, "", ownerAuthorizationHeaders).statusCode()).isEqualTo(204);
        assertThat(api("GET", sessionsPath, "", ownerAuthorizationHeaders).body()).isEqualTo("[]");
    }

    private void verifyDisabledSubjectRollsBackPendingAiTurn(String accessToken, Map<String, String> headers)
        throws Exception {
        var started = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"korean\"}", headers);
        String sessionPath = started.headers().firstValue("Location").orElseThrow();
        var enteredAi = new CountDownLatch(1);
        var completeAi = new CountDownLatch(1);
        doAnswer(invocation -> {
            enteredAi.countDown();
            assertThat(completeAi.await(15, TimeUnit.SECONDS)).isTrue();
            return "대기 중 생성한 힌트";
        }).when(hintGeneratorPort).generateHint(any());

        try (var subscription = new LearningSubscription(sessionPath, accessToken);
             var executor = Executors.newSingleThreadExecutor()) {
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("subscribed");
            int messageId = JsonPath.read(api("POST", sessionPath + "/messages/student",
                "{\"messageText\":\"30 / 5?\"}", headers).body(), "$.messageId");
            assertThat(JsonPath.<List<Integer>>read(subscription.next().toString(), "$.messages[*].messageId"))
                .containsExactly(messageId);
            String replyPath = sessionPath + "/messages/" + messageId + "/reply";
            var turn = executor.submit(() -> api("POST", replyPath, "", headers));
            try {
                assertThat(enteredAi.await(5, TimeUnit.SECONDS)).isTrue();
                setKoreanSubjectEnabled(false);
                assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("changed");
                completeAi.countDown();
                var rejected = turn.get(5, TimeUnit.SECONDS);
                assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(409);
                assertThat(JsonPath.<String>read(rejected.body(), "$.code")).isEqualTo("SUBJECT_DISABLED");
                var detail = api("GET", sessionPath, "", headers);
                assertThat(JsonPath.<String>read(detail.body(), "$.learningSession.state")).isEqualTo("AWAITING_QUESTION");
                assertThat(JsonPath.<Boolean>read(detail.body(), "$.learningSession.subjectEnabled")).isFalse();
                assertThat(historyRoles(sessionPath, headers)).containsExactly("STUDENT");

                setKoreanSubjectEnabled(true);
                assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("changed");
                var resumed = api("POST", replyPath, "", headers);
                assertThat(resumed.statusCode()).as(resumed.body()).isEqualTo(200);
            } finally {
                completeAi.countDown();
                setKoreanSubjectEnabled(true);
            }
        }
    }

    private void setKoreanSubjectEnabled(boolean enabled) throws Exception {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("update learning_subject set enabled = ? where code = 'korean'")) {
            statement.setBoolean(1, enabled);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    @Test
    void learningSubscriptionsDeliverCommittedChangesAndRecoverFromHttpHistory() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var loginResponse = login(loginId);
        var headers = bearer(loginResponse);
        String accessToken = JsonPath.read(loginResponse.body(), "$.accessToken");
        verifyDisabledSubjectRollsBackPendingAiTurn(accessToken, headers);
        String sessionPath = api("POST", "/api/learning/sessions", MATH_SUBJECT, headers)
            .headers().firstValue("Location").orElseThrow();

        try (var first = new LearningSubscription(sessionPath, accessToken);
             var second = new LearningSubscription(sessionPath, accessToken)) {
            assertThat(JsonPath.<String>read(first.next().toString(), "$.type")).isEqualTo("subscribed");
            assertThat(JsonPath.<String>read(second.next().toString(), "$.type")).isEqualTo("subscribed");
            var messageBody = "{\"messageText\":\"30 / 5?\"}";
            var saved = api("POST", sessionPath + "/messages/student", messageBody, headers);
            int messageId = JsonPath.read(saved.body(), "$.messageId");
            var change = first.next().toString();
            assertThat(JsonPath.<String>read(change, "$.type")).isEqualTo("changed");
            assertThat(JsonPath.<List<Integer>>read(change, "$.messages[*].messageId"))
                .containsExactly(messageId);
            assertThat(JsonPath.<List<Integer>>read(second.next().toString(), "$.messages[*].messageId"))
                .containsExactly(messageId);

            second.close();
            // 실패한 답변은 알리지 않고, 같은 메시지로 다시 요청할 수 있다.
            doThrow(new IllegalStateException("test model failure")).when(hintGeneratorPort).generateHint(any());
            assertThat(api("POST", sessionPath + "/messages/" + messageId + "/reply", "", headers).statusCode())
                .isEqualTo(502);
            doReturn("어떻게 풀 수 있을까?").when(hintGeneratorPort).generateHint(any());
            var reply = api("POST", sessionPath + "/messages/" + messageId + "/reply", "", headers);
            assertThat(reply.statusCode()).isEqualTo(200);
            int replyId = JsonPath.read(reply.body(), "$.reply.messageId");
            assertThat(JsonPath.<List<Integer>>read(first.next().toString(), "$.messages[*].messageId"))
                .contains(messageId, replyId);

            try (var reconnected = new LearningSubscription(sessionPath, accessToken)) {
                assertThat(JsonPath.<String>read(reconnected.next().toString(), "$.type")).isEqualTo("subscribed");
                var history = api("GET", sessionPath + "/history", "", headers);
                assertThat(JsonPath.<List<Integer>>read(history.body(), "$[*].messageId")).contains(messageId, replyId);

                assertThat(finish(sessionPath, headers).statusCode()).isEqualTo(200);
                assertThat(messageRoles(reconnected.next())).containsExactly("STUDENT");
                assertThat(JsonPath.<String>read(reconnected.next().toString(), "$.learningSession.state"))
                    .isEqualTo("COMPLETED");
                // 답변 변경을 한 번만 받았으면 기존 구독의 다음 알림은 완료 요청 메시지와 완료 변경이다.
                assertThat(messageRoles(first.next())).containsExactly("STUDENT");
                assertThat(JsonPath.<String>read(first.next().toString(), "$.learningSession.state"))
                    .isEqualTo("COMPLETED");
                assertThat(api("DELETE", sessionPath, "", headers).statusCode()).isEqualTo(204);
                assertThat(reconnected.next()).isEqualTo(4404);
            }
        }
    }

    @Test
    void learningSubscriptionsEnforceOriginRoleOwnershipAndLogout() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var loginResponse = login(loginId);
        String sessionPath = api("POST", "/api/learning/sessions", MATH_SUBJECT, bearer(loginResponse))
            .headers().firstValue("Location").orElseThrow();
        String accessToken = JsonPath.read(loginResponse.body(), "$.accessToken");
        String otherLoginId = newLoginId();
        register(otherLoginId);
        String otherToken = JsonPath.read(login(otherLoginId).body(), "$.accessToken");
        String parentLoginId = newLoginId();
        assertThat(registerAccount(parentLoginId).statusCode()).isEqualTo(201);
        String parentToken = JsonPath.read(login(parentLoginId).body(), "$.accessToken");

        try (var client = HttpClient.newHttpClient()) {
            assertThatThrownBy(() -> client.newWebSocketBuilder().header("Origin", "https://untrusted.example")
                .buildAsync(socketUri(sessionPath), new WebSocket.Listener() { }).join())
                .hasCauseInstanceOf(WebSocketHandshakeException.class);
        }

        try (var invalid = new LearningSubscription(sessionPath, "invalid");
             var other = new LearningSubscription(sessionPath, otherToken);
             var parent = new LearningSubscription(sessionPath, parentToken);
             var owner = new LearningSubscription(sessionPath, accessToken)) {
            assertThat(invalid.next()).isEqualTo(4401);
            assertThat(other.next()).isEqualTo(4404);
            assertThat(parent.next()).isEqualTo(4404);
            assertThat(JsonPath.<String>read(owner.next().toString(), "$.type")).isEqualTo("subscribed");
            String refreshToken = JsonPath.read(loginResponse.body(), "$.refreshToken");
            assertThat(api("POST", "/api/auth/logout", refreshTokenRequestBody(refreshToken), Map.of()).statusCode())
                .isEqualTo(204);
            assertThat(owner.next()).isEqualTo(4401);
        }
    }

    @Test
    void parentStudentChangesUseTheConfiguredBrowserOriginAndCsrf() throws Exception {
        String students = "/api/parent/students";
        String origin = "http://localhost:5173";
        var preflight = api("OPTIONS", students, "", Map.of(
            "Origin", origin, "Access-Control-Request-Method", "POST",
            "Access-Control-Request-Headers", "authorization,content-type,x-ai-tutor-web,x-xsrf-token"));
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
        var subjectsPreflight = api("OPTIONS", students + "/" + UUID.randomUUID() + "/subjects", "", Map.of(
            "Origin", origin, "Access-Control-Request-Method", "PUT",
            "Access-Control-Request-Headers", "authorization,content-type,x-ai-tutor-web,x-xsrf-token"));
        assertThat(subjectsPreflight.statusCode()).isEqualTo(200);
        assertThat(subjectsPreflight.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);

        String parentLoginId = newLoginId();
        assertThat(registerAccount(parentLoginId).statusCode()).isEqualTo(201);
        String auth = bearer(login(parentLoginId)).get("Authorization");
        String body = """
            {"loginId":"%s","nickname":"learner","schoolLevel":"ELEMENTARY","grade":1,"password":"ExamplePassword42"}
            """.formatted(newLoginId());
        var headers = Map.of("Origin", origin, "Authorization", auth, "X-AI-Tutor-Web", "1");
        assertThat(api("POST", students, body, headers).statusCode()).isEqualTo(csrfEnabled ? 403 : 201);
        if (csrfEnabled) {
            var csrf = api("GET", "/api/auth/csrf", "", Map.of("Origin", origin));
            var signedHeaders = new java.util.HashMap<>(headers);
            signedHeaders.put("Cookie", csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0]);
            signedHeaders.put(JsonPath.read(csrf.body(), "$.headerName"), JsonPath.read(csrf.body(), "$.token"));
            assertThat(api("POST", students, body, signedHeaders).statusCode()).isEqualTo(201);
        }
    }

    private URI socketUri(String sessionPath) {
        return URI.create("ws://localhost:" + port + sessionPath + "/updates");
    }

    private final class LearningSubscription implements AutoCloseable, WebSocket.Listener {
        private final HttpClient client = HttpClient.newHttpClient();
        private final LinkedBlockingQueue<Object> updates = new LinkedBlockingQueue<>();
        private final StringBuilder pending = new StringBuilder();
        private final WebSocket socket;

        LearningSubscription(String sessionPath, String accessToken) throws Exception {
            socket = client.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                .buildAsync(socketUri(sessionPath), this).get(10, TimeUnit.SECONDS);
            socket.sendText(accessToken, true).get(10, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            pending.append(data);
            if (last) {
                updates.add(pending.toString());
                pending.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            updates.add(statusCode);
            return null;
        }

        Object next() throws InterruptedException {
            var update = updates.poll(10, TimeUnit.SECONDS);
            assertThat(update).as("next WebSocket message or close code").isNotNull();
            return update;
        }

        @Override
        public void close() {
            socket.abort();
            client.close();
        }
    }

    @Test
    void rotatesRefreshTokensAndRevokesTheLoginOnReplayOrLogout() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var loginResponse = login(loginId);
        String originalRefreshToken = JsonPath.read(loginResponse.body(), "$.refreshToken");
        var refreshResponse = api("POST", "/api/auth/refresh", refreshTokenRequestBody(originalRefreshToken), Map.of());
        assertThat(refreshResponse.statusCode()).isEqualTo(200);
        String rotatedRefreshToken = JsonPath.read(refreshResponse.body(), "$.refreshToken");
        assertThat(rotatedRefreshToken).isNotEqualTo(originalRefreshToken);
        assertThat(api("POST", "/api/auth/refresh", refreshTokenRequestBody(originalRefreshToken), Map.of())
            .statusCode()).isEqualTo(401);
        assertThat(api("POST", "/api/auth/refresh", refreshTokenRequestBody(rotatedRefreshToken), Map.of())
            .statusCode()).isEqualTo(401);

        var secondLoginResponse = login(loginId);
        String secondLoginRefreshToken = JsonPath.read(secondLoginResponse.body(), "$.refreshToken");
        assertThat(api("POST", "/api/auth/logout", refreshTokenRequestBody(secondLoginRefreshToken), Map.of())
            .statusCode()).isEqualTo(204);
        assertThat(api("POST", "/api/auth/refresh", refreshTokenRequestBody(secondLoginRefreshToken), Map.of())
            .statusCode()).isEqualTo(401);
    }

    @Test
    void concurrentRefreshConsumesTheTokenOnlyOnce() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        String originalRefreshToken = JsonPath.read(login(loginId).body(), "$.refreshToken");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> api("POST", "/api/auth/refresh",
                refreshTokenRequestBody(originalRefreshToken), Map.of()));
            var second = executor.submit(() -> api("POST", "/api/auth/refresh",
                refreshTokenRequestBody(originalRefreshToken), Map.of()));
            var refreshResponses = List.of(first.get(), second.get());
            assertThat(refreshResponses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 401);
            String rotatedRefreshToken = JsonPath.read(refreshResponses.stream()
                .filter(refreshResponse -> refreshResponse.statusCode() == 200)
                .findFirst()
                .orElseThrow()
                .body(), "$.refreshToken");
            assertThat(api("POST", "/api/auth/refresh", refreshTokenRequestBody(rotatedRefreshToken), Map.of())
                .statusCode()).isEqualTo(401);
        }
    }

    @Test
    void refreshRespectsTheAbsoluteLoginExpiry() throws Exception {
        String loginId = newLoginId();
        UUID accountId = UUID.fromString(JsonPath.read(register(loginId).body(), "$.studentId"));
        String originalRefreshToken = JsonPath.read(login(loginId).body(), "$.refreshToken");
        var loginSessionExpiresAt = Instant.now().plusSeconds(60);
        try (var connection = dataSource.getConnection();
             var loginSessionExpiryUpdate = connection.prepareStatement("""
                 update auth_login_session set absolute_expires_at = ?,
                     updated_at = current_timestamp, updated_by = 'system'
                 where user_id = ?
                 """)) {
            loginSessionExpiryUpdate.setObject(1, loginSessionExpiresAt.atOffset(ZoneOffset.UTC));
            loginSessionExpiryUpdate.setObject(2, accountId);
            assertThat(loginSessionExpiryUpdate.executeUpdate()).isEqualTo(1);
        }
        var refreshResponse = api("POST", "/api/auth/refresh", refreshTokenRequestBody(originalRefreshToken), Map.of());
        assertThat(refreshResponse.statusCode()).isEqualTo(200);
        Instant accessTokenExpiresAt = Instant.parse(JsonPath.read(refreshResponse.body(), "$.expiresAt"));
        assertThat(accessTokenExpiresAt)
            .isBetween(loginSessionExpiresAt.minusMillis(1), loginSessionExpiresAt.plusMillis(1));
        try (var connection = dataSource.getConnection();
             var refreshTokenExpiryQuery = connection.prepareStatement("""
                 select refresh_token.expires_at from auth_refresh_token refresh_token
                 join auth_login_session login_session on login_session.id = refresh_token.login_session_id
                 where login_session.user_id = ? and refresh_token.used_at is null
                 """)) {
            refreshTokenExpiryQuery.setObject(1, accountId);
            try (var refreshTokenExpiryRow = refreshTokenExpiryQuery.executeQuery()) {
                assertThat(refreshTokenExpiryRow.next()).isTrue();
                assertThat(refreshTokenExpiryRow.getObject("expires_at", OffsetDateTime.class).toInstant())
                    .isEqualTo(accessTokenExpiresAt);
            }
        }
    }

    @Test
    void browserRefreshUsesHttpOnlyCookieAndHonorsCsrfSetting() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var getCsrfResponse = api("GET", "/api/auth/csrf", "", Map.of());
        assertThat(getCsrfResponse.statusCode()).isEqualTo(200);
        String csrfCookiePair = getCsrfResponse.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        String csrfHeaderName = JsonPath.read(getCsrfResponse.body(), "$.headerName");
        String csrfToken = JsonPath.read(getCsrfResponse.body(), "$.token");
        Map<String, String> browserLoginHeaders = Map.of("X-AI-Tutor-Web", "1", "Cookie", csrfCookiePair,
            csrfHeaderName, csrfToken);
        var loginResponse = api("POST", "/api/auth/login", loginRequestBody(loginId), browserLoginHeaders);
        assertThat(loginResponse.statusCode()).isEqualTo(200);
        assertThat(loginResponse.body()).doesNotContain("refreshToken");
        String refreshTokenSetCookieHeader = loginResponse.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(refreshTokenSetCookieHeader).contains("HttpOnly", "Secure", "SameSite=Lax");
        String cookieRequestHeaderValue = csrfCookiePair + "; " + refreshTokenSetCookieHeader.split(";", 2)[0];
        var refreshWithoutCsrfResponse = api("POST", "/api/auth/refresh", "",
            Map.of("X-AI-Tutor-Web", "1", "Cookie", cookieRequestHeaderValue));
        assertThat(refreshWithoutCsrfResponse.statusCode()).isEqualTo(csrfEnabled ? 403 : 200);
        if (csrfEnabled) {
            assertThat(api("POST", "/api/auth/refresh", "",
                Map.of("X-AI-Tutor-Web", "1", "Cookie", cookieRequestHeaderValue,
                csrfHeaderName, csrfToken)).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void rejectsDuplicateRegistrationWithConflict() throws Exception {
        String loginId = newLoginId();
        assertThat(registerAccount(loginId).statusCode()).isEqualTo(201);
        assertThat(registerAccount(loginId.toUpperCase(java.util.Locale.ROOT)).statusCode()).isEqualTo(409);
    }

    private static String newLoginId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private HttpResponse<String> register(String loginId) throws Exception {
        return createStudent(loginId, "ELEMENTARY", 3, "math", "korean");
    }

    /** 테스트가 함께 쓰는 부모가 학생을 만들고 주어진 과목을 지정한다. */
    private HttpResponse<String> createStudent(String loginId, String schoolLevel, int grade, String... subjectCodes)
        throws Exception {
        var parentHeaders = sharedParent();
        var response = api("POST", "/api/parent/students", """
            {"loginId":"%s","nickname":"learner","schoolLevel":"%s","grade":%d,"password":"ExamplePassword42"}
            """.formatted(loginId, schoolLevel, grade), parentHeaders);
        assertThat(response.statusCode()).isEqualTo(201);
        String studentId = JsonPath.read(response.body(), "$.studentId");
        var assigned = assignSubjects(studentId, parentHeaders, subjectCodes);
        assertThat(assigned.statusCode()).as(assigned.body()).isEqualTo(200);
        return response;
    }

    // 가입은 주소별로 분당 횟수가 제한되므로 학생을 만드는 부모 하나를 함께 쓴다.
    private Map<String, String> sharedParent() throws Exception {
        if (sharedParentHeaders == null) {
            String parentLoginId = newLoginId();
            assertThat(registerAccount(parentLoginId).statusCode()).isEqualTo(201);
            sharedParentHeaders = bearer(login(parentLoginId));
        }
        return sharedParentHeaders;
    }

    // 헤더를 따로 주지 않는 요청은 수학과 국어를 지정받은 이 학생으로 보낸다.
    private Map<String, String> sharedStudent() throws Exception {
        if (sharedStudentHeaders == null) {
            String loginId = newLoginId();
            sharedStudentId = JsonPath.read(register(loginId).body(), "$.studentId");
            sharedStudentHeaders = bearer(login(loginId));
        }
        return sharedStudentHeaders;
    }

    private HttpResponse<String> sendMessage(String sessionPath, String messageBody) throws Exception {
        return sendMessage(sessionPath, messageBody, sharedStudent());
    }

    /** 학생 메시지를 저장하고 그 메시지의 답변을 요청한다. 저장이 거부되면 그 응답을 돌려준다. */
    private HttpResponse<String> sendMessage(String sessionPath, String messageBody, Map<String, String> headers)
        throws Exception {
        var saved = api("POST", sessionPath + "/messages/student", messageBody, headers);
        if (saved.statusCode() != 200) {
            return saved;
        }
        Number messageId = JsonPath.read(saved.body(), "$.messageId");
        return api("POST", sessionPath + "/messages/" + messageId + "/reply", "", headers);
    }

    private HttpResponse<String> finish(String sessionPath) throws Exception {
        return finish(sessionPath, sharedStudent());
    }

    private HttpResponse<String> finish(String sessionPath, Map<String, String> headers) throws Exception {
        return sendMessage(sessionPath, "{\"messageText\":\"여기까지 할게요\"}", headers);
    }

    private int unreadParentMessages(String sessionPath, Map<String, String> headers) throws Exception {
        return JsonPath.read(api("GET", sessionPath, "", headers).body(), "$.learningSession.unreadParentMessages");
    }

    private List<String> historyRoles(String sessionPath, Map<String, String> headers) throws Exception {
        return JsonPath.read(api("GET", sessionPath + "/history", "", headers).body(), "$[*].role");
    }

    private static List<String> messageRoles(Object change) {
        return JsonPath.read(change.toString(), "$.messages[*].role");
    }

    private HttpResponse<String> assignSubjects(String studentId, Map<String, String> parentHeaders,
                                                String... subjectCodes) throws Exception {
        String codes = java.util.Arrays.stream(subjectCodes).map(code -> "\"" + code + "\"")
            .collect(Collectors.joining(","));
        return api("PUT", "/api/parent/students/" + studentId + "/subjects", "{\"subjectCodes\":[" + codes + "]}",
            parentHeaders);
    }

    private HttpResponse<String> registerAccount(String loginId) throws Exception {
        return api("POST", "/api/auth/register", """
            {"loginId":"%s","nickname":"parent","password":"ExamplePassword42"}
            """.formatted(loginId), Map.of());
    }

    private HttpResponse<String> login(String loginId) throws Exception {
        var loginResponse = api("POST", "/api/auth/login", loginRequestBody(loginId), Map.of());
        assertThat(loginResponse.statusCode()).isEqualTo(200);
        return loginResponse;
    }

    private static Map<String, String> bearer(HttpResponse<String> loginResponse) {
        return Map.of("Authorization", "Bearer " + JsonPath.<String>read(loginResponse.body(), "$.accessToken"));
    }

    private static String loginRequestBody(String loginId) {
        return "{\"loginId\":\"%s\",\"password\":\"ExamplePassword42\"}".formatted(loginId);
    }

    private static String refreshTokenRequestBody(String refreshToken) {
        return "{\"refreshToken\":\"%s\"}".formatted(refreshToken);
    }

    private HttpResponse<String> api(
        String method, String requestPath, String jsonRequestBody, Map<String, String> headers)
        throws Exception {
        return request(method, requestPath, "application/json", jsonRequestBody, headers);
    }

    @Test
    void listsVisibleSubjectsAndCreatesIndependentSessionsBySubject() throws Exception {
        var listSubjectsResponse = request("GET", "/api/learning/subjects", null, "");
        assertThat(listSubjectsResponse.statusCode()).isEqualTo(200);
        assertThat(listSubjectsResponse.body()).contains("math", "수학", "korean", "국어");

        String sessionsPath = "/api/learning/sessions";
        var firstCreateSessionResponse = request("POST", sessionsPath, "application/json",
            "{\"subjectCode\":\"korean\"}");
        var secondCreateSessionResponse = request("POST", sessionsPath, "application/json",
            "{\"subjectCode\":\"korean\"}");
        assertThat(firstCreateSessionResponse.statusCode()).isEqualTo(201);
        assertThat(secondCreateSessionResponse.statusCode()).isEqualTo(201);
        assertThat(JsonPath.<String>read(firstCreateSessionResponse.body(), "$.learningSession.subjectName"))
            .isEqualTo("국어");
        assertThat(secondCreateSessionResponse.headers().firstValue("Location"))
            .isNotEqualTo(firstCreateSessionResponse.headers().firstValue("Location"));
        String firstSessionPath = firstCreateSessionResponse.headers().firstValue("Location").orElseThrow();
        assertThat(request("GET", firstSessionPath, null, "").body()).contains("\"subjectCode\":\"korean\"");
        var sendMessageResponse = sendMessage(firstSessionPath, "{\"messageText\":\"국어 지문을 풀어 볼까요?\"}");
        assertThat(sendMessageResponse.body()).contains("SOLVING", "\"subjectCode\":\"korean\"");
        assertThat(request("POST", sessionsPath, null, "").statusCode()).isEqualTo(400);
        assertThat(request("POST", sessionsPath, "application/json", "{}").statusCode()).isEqualTo(400);
        assertThat(request("POST", sessionsPath, "application/json", "{\"subjectCode\":\" \"}").statusCode())
            .isEqualTo(400);
    }

    @Test
    void parentAssignmentsDecideTheStudentsSubjectsAndLearning() throws Exception {
        String parentLoginId = newLoginId();
        assertThat(registerAccount(parentLoginId).statusCode()).isEqualTo(201);
        var parentHeaders = bearer(login(parentLoginId));
        String studentLoginId = newLoginId();
        String studentId = JsonPath.read(api("POST", "/api/parent/students", """
            {"loginId":"%s","nickname":"learner","schoolLevel":"ELEMENTARY","grade":2,"password":"ExamplePassword42"}
            """.formatted(studentLoginId), parentHeaders).body(), "$.studentId");
        var studentHeaders = bearer(login(studentLoginId));
        String subjectsPath = "/api/parent/students/" + studentId + "/subjects";
        String sessionsPath = "/api/learning/sessions";

        var initial = api("GET", subjectsPath, "", parentHeaders);
        assertThat(initial.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(initial.body(), "$.eligibleSubjects[*].subjectCode"))
            .containsExactly("math", "korean");
        assertThat(JsonPath.<List<String>>read(initial.body(), "$.assignedSubjectCodes")).isEmpty();
        assertThat(api("GET", "/api/learning/subjects", "", studentHeaders).body()).isEqualTo("[]");
        assertThat(api("POST", sessionsPath, "{\"subjectCode\":\"math\"}", studentHeaders).statusCode())
            .isEqualTo(409);

        // 형식이 틀리면 400, 지정할 수 없는 코드가 섞이면 409로 전체를 거부하고 기존 지정을 유지한다.
        assertThat(api("PUT", subjectsPath, "{}", parentHeaders).statusCode()).isEqualTo(400);
        assertThat(assignSubjects(studentId, parentHeaders, "math", "math").statusCode()).isEqualTo(400);
        var unknownSubject = assignSubjects(studentId, parentHeaders, "math", "unknown");
        assertThat(unknownSubject.statusCode()).as(unknownSubject.body()).isEqualTo(409);
        assertThat(JsonPath.<List<String>>read(api("GET", subjectsPath, "", parentHeaders).body(),
            "$.assignedSubjectCodes")).isEmpty();

        var assigned = assignSubjects(studentId, parentHeaders, "korean", "math");
        assertThat(assigned.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(assigned.body(), "$.assignedSubjectCodes"))
            .containsExactly("math", "korean");
        assertThat(subjectCodes(api("GET", "/api/learning/subjects", "", studentHeaders))).containsExactly("math", "korean");
        var mathSession = api("POST", sessionsPath, "{\"subjectCode\":\"math\"}", studentHeaders);
        assertThat(mathSession.statusCode()).isEqualTo(201);
        String mathPath = mathSession.headers().firstValue("Location").orElseThrow();
        var koreanPath = api("POST", sessionsPath, "{\"subjectCode\":\"korean\"}", studentHeaders)
            .headers().firstValue("Location").orElseThrow();
        String message = "{\"messageText\":\"30 / 5?\"}";
        assertThat(sendMessage(mathPath, message, studentHeaders).statusCode()).isEqualTo(200);

        // 지정을 해제하면 기록은 읽고 관리할 수 있지만 학습을 이어갈 수 없다.
        assertThat(assignSubjects(studentId, parentHeaders, "korean").statusCode()).isEqualTo(200);
        assertThat(subjectCodes(api("GET", "/api/learning/subjects", "", studentHeaders))).containsExactly("korean");
        var unassignedDetail = api("GET", mathPath, "", studentHeaders);
        assertThat(unassignedDetail.statusCode()).isEqualTo(200);
        // 목록에서 빠진 과목도 세션은 과목 이름을 알린다.
        assertThat(JsonPath.<String>read(unassignedDetail.body(), "$.learningSession.subjectName")).isEqualTo("수학");
        assertThat(JsonPath.<Boolean>read(unassignedDetail.body(), "$.learningSession.subjectPermitted")).isFalse();
        assertThat(JsonPath.<List<Boolean>>read(api("GET", sessionsPath, "", studentHeaders).body(),
            "$[?(@.subjectCode == 'korean')].subjectPermitted")).containsExactly(true);
        assertThat(JsonPath.<List<String>>read(api("GET", sessionsPath, "", studentHeaders).body(),
            "$[?(@.subjectCode == 'math')].subjectName")).containsExactly("수학");
        assertThat(api("GET", mathPath + "/history", "", studentHeaders).body()).contains("30 / 5?");
        assertThat(api("PATCH", mathPath, "{\"sessionTitle\":\"지난 수학\"}", studentHeaders).statusCode())
            .isEqualTo(200);
        for (var blocked : List.of(
            api("POST", mathPath + "/messages/student", message, studentHeaders),
            api("POST", mathPath + "/messages/1/reply", "", studentHeaders))) {
            assertThat(blocked.statusCode()).as(blocked.body()).isEqualTo(403);
            assertThat(JsonPath.<String>read(blocked.body(), "$.code")).isEqualTo("SUBJECT_NOT_PERMITTED");
        }
        assertThat(api("POST", sessionsPath, "{\"subjectCode\":\"math\"}", studentHeaders).statusCode())
            .isEqualTo(409);

        // 숨긴 과목은 목록과 새 지정 후보에서 빠지지만 기존 지정과 학습은 유지된다.
        setKoreanSubjectVisible(false);
        try {
            assertThat(api("GET", "/api/learning/subjects", "", studentHeaders).body()).isEqualTo("[]");
            var hidden = api("GET", subjectsPath, "", parentHeaders);
            assertThat(JsonPath.<List<String>>read(hidden.body(), "$.eligibleSubjects[*].subjectCode"))
                .containsExactly("math");
            assertThat(JsonPath.<List<String>>read(hidden.body(), "$.assignedSubjectCodes")).containsExactly("korean");
            assertThat(JsonPath.<Boolean>read(api("GET", koreanPath, "", studentHeaders).body(),
                "$.learningSession.subjectPermitted")).isTrue();
            assertThat(sendMessage(koreanPath, message, studentHeaders).statusCode()).isEqualTo(200);
            assertThat(assignSubjects(studentId, parentHeaders, "korean", "math").statusCode()).isEqualTo(200);
            // 부모가 뺀 지정은 과목을 다시 공개해도 돌아오지 않는다.
            assertThat(assignSubjects(studentId, parentHeaders, "math").statusCode()).isEqualTo(200);
            assertThat(assignSubjects(studentId, parentHeaders, "korean").statusCode()).isEqualTo(409);
        } finally {
            setKoreanSubjectVisible(true);
        }
        assertThat(subjectCodes(api("GET", "/api/learning/subjects", "", studentHeaders))).containsExactly("math");
        assertThat(sendMessage(koreanPath, message, studentHeaders).statusCode()).isEqualTo(403);
        assertThat(sendMessage(mathPath, "{\"messageText\":\"6\"}", studentHeaders).statusCode())
            .isEqualTo(200);

        String otherParentLoginId = newLoginId();
        assertThat(registerAccount(otherParentLoginId).statusCode()).isEqualTo(201);
        var otherParentHeaders = bearer(login(otherParentLoginId));
        assertThat(api("GET", subjectsPath, "", otherParentHeaders).statusCode()).isEqualTo(404);
        assertThat(assignSubjects(studentId, otherParentHeaders).statusCode()).isEqualTo(404);
        assertThat(api("GET", subjectsPath, "", studentHeaders).statusCode()).isEqualTo(403);
        assertThat(assignSubjects(studentId, parentHeaders).statusCode()).isEqualTo(200);
        assertThat(api("GET", "/api/learning/subjects", "", studentHeaders).body()).isEqualTo("[]");
    }

    @Test
    void removingTheAssignmentDuringAnAiCallRollsBackTheTurn() throws Exception {
        String loginId = newLoginId();
        String studentId = JsonPath.read(createStudent(loginId, "ELEMENTARY", 4, "math").body(), "$.studentId");
        var headers = bearer(login(loginId));
        String sessionPath = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"math\"}", headers)
            .headers().firstValue("Location").orElseThrow();
        var enteredAi = new CountDownLatch(1);
        var completeAi = new CountDownLatch(1);
        doAnswer(invocation -> {
            enteredAi.countDown();
            assertThat(completeAi.await(15, TimeUnit.SECONDS)).isTrue();
            return "대기 중 생성한 힌트";
        }).when(hintGeneratorPort).generateHint(any());

        try (var executor = Executors.newSingleThreadExecutor()) {
            var turn = executor.submit(() -> sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}", headers));
            try {
                assertThat(enteredAi.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(assignSubjects(studentId, sharedParent()).statusCode()).isEqualTo(200);
            } finally {
                completeAi.countDown();
            }
            var rejected = turn.get(5, TimeUnit.SECONDS);
            assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(403);
        }
        assertThat(JsonPath.<String>read(api("GET", sessionPath, "", headers).body(), "$.learningSession.state"))
            .isEqualTo("AWAITING_QUESTION");
        assertThat(historyRoles(sessionPath, headers)).containsExactly("STUDENT");
    }

    @Test
    void parentsFollowTheirStudentsSessionsAndKeepTheHistory() throws Exception {
        String loginId = newLoginId();
        String studentId = JsonPath.read(createStudent(loginId, "ELEMENTARY", 5, "math").body(), "$.studentId");
        var studentHeaders = bearer(login(loginId));
        var parentHeaders = sharedParent();
        String sessionPath = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"math\"}", studentHeaders)
            .headers().firstValue("Location").orElseThrow();
        String sessionId = sessionPath.substring(sessionPath.lastIndexOf('/') + 1);
        var upload = request("POST", sessionPath + "/photo", "multipart/form-data; boundary=photo-test",
            "--photo-test\r\nContent-Disposition: form-data; name=\"photo\"; filename=\"exercise.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n" + new String(JPEG, ISO_8859_1)
                + "\r\n--photo-test--\r\n", studentHeaders);
        assertThat(upload.statusCode()).as(upload.body()).isEqualTo(200);
        Number problemId = JsonPath.read(upload.body(), "$.problem.problemId");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}", studentHeaders)
            .statusCode()).isEqualTo(200);

        String sessions = "/api/parent/students/" + studentId + "/sessions";
        String parentSession = sessions + "/" + sessionId;
        var list = api("GET", sessions, "", parentHeaders);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(list.body(), "$[*].sessionId")).containsExactly(sessionId);
        assertThat(JsonPath.<List<Boolean>>read(list.body(), "$[*].subjectEnabled")).containsExactly(true);
        assertThat(Instant.parse(JsonPath.read(list.body(), "$[0].lastActivityAt")))
            .isEqualTo(lastActivityAt(UUID.fromString(sessionId)));
        assertThat(api("GET", sessions + "?scope=finished", "", parentHeaders).statusCode()).isEqualTo(400);
        var detail = api("GET", parentSession, "", parentHeaders);
        assertThat(JsonPath.<String>read(detail.body(), "$.learningSession.state")).isEqualTo("SOLVING");
        assertThat(JsonPath.<Number>read(detail.body(), "$.problem.problemId")).isEqualTo(problemId);
        assertThat(JsonPath.<List<String>>read(api("GET", parentSession + "/history?latest=true", "", parentHeaders)
            .body(), "$[*].content")).containsExactly("30 / 5?", "30 / 5?",
            "문제에서 알고 있는 숫자와 구해야 하는 것은 무엇일까?");
        assertThat(api("GET", parentSession + "/problems/" + problemId + "/hints", "", parentHeaders).body())
            .isEqualTo("[]");
        var image = api("GET", parentSession + "/problems/" + problemId + "/image", "", parentHeaders);
        assertThat(image.statusCode()).isEqualTo(200);
        assertThat(image.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(api("GET", parentSession + "/problems/999999/image", "", parentHeaders).statusCode())
            .isEqualTo(404);
        assertThat(api("GET", parentSession + "/problems/999999/hints", "", parentHeaders).statusCode())
            .isEqualTo(404);

        // 다른 부모, 연결되지 않은 학생 경로, 학생 역할과 부모의 학생용 변경 요청은 거부한다.
        String otherParentLoginId = newLoginId();
        assertThat(registerAccount(otherParentLoginId).statusCode()).isEqualTo(201);
        var otherParentLogin = login(otherParentLoginId);
        var otherParentHeaders = bearer(otherParentLogin);
        assertThat(api("GET", sessions, "", otherParentHeaders).statusCode()).isEqualTo(404);
        assertThat(api("GET", parentSession, "", otherParentHeaders).statusCode()).isEqualTo(404);
        String otherStudentId = JsonPath.read(createStudent(newLoginId(), "ELEMENTARY", 5).body(), "$.studentId");
        assertThat(api("GET", "/api/parent/students/" + otherStudentId + "/sessions/" + sessionId, "", parentHeaders)
            .statusCode()).isEqualTo(404);
        assertThat(api("GET", parentSession, "", studentHeaders).statusCode()).isEqualTo(403);
        assertThat(finish(sessionPath, parentHeaders).statusCode()).isEqualTo(403);

        String parentToken = sharedParentHeaders.get("Authorization").substring("Bearer ".length());
        String otherParentToken = JsonPath.read(otherParentLogin.body(), "$.accessToken");
        String studentToken = studentHeaders.get("Authorization").substring("Bearer ".length());
        try (var subscription = new LearningSubscription(parentSession, parentToken);
             var otherParent = new LearningSubscription(parentSession, otherParentToken);
             var student = new LearningSubscription(parentSession, studentToken)) {
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("subscribed");
            assertThat(otherParent.next()).isEqualTo(4404);
            assertThat(student.next()).isEqualTo(4404);

            var saved = api("POST", sessionPath + "/messages/student", "{\"messageText\":\"힌트 주세요\"}",
                studentHeaders);
            int messageId = JsonPath.read(saved.body(), "$.messageId");
            assertThat(JsonPath.<List<Integer>>read(subscription.next().toString(), "$.messages[*].messageId"))
                .containsExactly(messageId);
            var reply = api("POST", sessionPath + "/messages/" + messageId + "/reply", "", studentHeaders);
            assertThat(reply.statusCode()).isEqualTo(200);
            int replyId = JsonPath.read(reply.body(), "$.reply.messageId");
            assertThat(JsonPath.<List<Integer>>read(subscription.next().toString(), "$.messages[*].messageId"))
                .contains(replyId);
            assertThat(JsonPath.<List<Integer>>read(api("GET", parentSession + "/history?beforeMessageId="
                + (replyId + 1), "", parentHeaders).body(), "$[*].messageId")).contains(messageId, replyId);

            // 학생이 문제를 마쳐도 부모 구독은 유지되고 완료 상태를 받는다.
            assertThat(finish(sessionPath, studentHeaders).statusCode()).isEqualTo(200);
            assertThat(messageRoles(subscription.next())).containsExactly("STUDENT");
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.learningSession.state"))
                .isEqualTo("COMPLETED");

            // 완료된 세션도 열람할 수 있고, 진행 중 목록에서만 빠진다.
            assertThat(JsonPath.<String>read(api("GET", parentSession, "", parentHeaders).body(),
                "$.learningSession.state")).isEqualTo("COMPLETED");
            assertThat(JsonPath.<List<Integer>>read(api("GET", parentSession + "/history", "", parentHeaders).body(),
                "$[*].messageId")).contains(messageId, replyId);
            assertThat(api("GET", parentSession + "/problems/" + problemId + "/image", "", parentHeaders)
                .statusCode()).isEqualTo(200);
            var hints = api("GET", parentSession + "/problems/" + problemId + "/hints", "", parentHeaders);
            assertThat(JsonPath.<List<Integer>>read(hints.body(), "$[*].hintNumber")).containsExactly(1);
            assertThat(JsonPath.<List<String>>read(hints.body(), "$[*].content"))
                .containsExactly(JsonPath.<String>read(reply.body(), "$.reply.content"));
            assertThat(api("GET", sessions, "", parentHeaders).body()).isEqualTo("[]");
            assertThat(api("GET", sessions + "?scope=active", "", parentHeaders).body()).isEqualTo("[]");
            assertThat(JsonPath.<List<String>>read(api("GET", sessions + "?scope=all", "", parentHeaders).body(),
                "$[*].state")).containsExactly("COMPLETED");

            // 같은 세션에서 새 문제를 시작하면 같은 구독으로 이어서 받는다.
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"12 / 4?\"}", studentHeaders)
                .statusCode()).isEqualTo(200);
            assertThat(messageRoles(subscription.next())).containsExactly("STUDENT");
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.learningSession.state"))
                .isNotEqualTo("COMPLETED");

            // 완료된 세션을 연 부모도 구독할 수 있다. 세션을 지우면 두 구독 모두 닫힌다.
            assertThat(finish(sessionPath, studentHeaders).statusCode()).isEqualTo(200);
            assertThat(messageRoles(subscription.next())).containsExactly("STUDENT");
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.learningSession.state"))
                .isEqualTo("COMPLETED");
            try (var completed = new LearningSubscription(parentSession, parentToken)) {
                assertThat(JsonPath.<String>read(completed.next().toString(), "$.type")).isEqualTo("subscribed");
                assertThat(api("DELETE", sessionPath, "", studentHeaders).statusCode()).isEqualTo(204);
                assertThat(subscription.next()).isEqualTo(4404);
                assertThat(completed.next()).isEqualTo(4404);
            }
        }
        assertThat(api("GET", parentSession, "", parentHeaders).statusCode()).isEqualTo(404);
        assertThat(api("GET", sessions + "?scope=all", "", parentHeaders).body()).isEqualTo("[]");
    }

    @Test
    void parentHistoryListsAllSessionsByRecentActivity() throws Exception {
        String loginId = newLoginId();
        String studentId = JsonPath.read(createStudent(loginId, "ELEMENTARY", 5, "math").body(), "$.studentId");
        var studentHeaders = bearer(login(loginId));
        var created = new java.util.ArrayList<String>();
        for (int i = 0; i < 3; i++) {
            String path = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"math\"}", studentHeaders)
                .headers().firstValue("Location").orElseThrow();
            created.add(path);
        }
        String first = created.get(0), second = created.get(1), third = created.get(2);
        // 가장 먼저 만든 세션에서 마지막으로 학습하고, 두 번째 세션은 마친다.
        assertThat(sendMessage(second, "{\"messageText\":\"8 / 2?\"}", studentHeaders)
            .statusCode()).isEqualTo(200);
        assertThat(finish(second, studentHeaders).statusCode()).isEqualTo(200);
        assertThat(sendMessage(first, "{\"messageText\":\"9 / 3?\"}", studentHeaders)
            .statusCode()).isEqualTo(200);
        java.util.function.Function<String, String> id = path -> path.substring(path.lastIndexOf('/') + 1);

        String sessions = "/api/parent/students/" + studentId + "/sessions";
        var parentHeaders = sharedParent();
        var all = api("GET", sessions + "?scope=all", "", parentHeaders);
        assertThat(all.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(all.body(), "$[*].sessionId"))
            .containsExactly(id.apply(first), id.apply(second), id.apply(third));
        assertThat(JsonPath.<List<String>>read(all.body(), "$[*].state"))
            .containsExactly("SOLVING", "COMPLETED", "AWAITING_QUESTION");
        assertThat(JsonPath.<List<String>>read(api("GET", sessions + "?scope=all&offset=1&limit=1", "",
            parentHeaders).body(), "$[*].sessionId")).containsExactly(id.apply(second));
        // scope를 생략하면 지금처럼 진행 중 세션만 세션 ID 순으로 돌려준다.
        assertThat(JsonPath.<List<String>>read(api("GET", sessions, "", parentHeaders).body(), "$[*].sessionId"))
            .containsExactlyElementsOf(java.util.stream.Stream.of(first, third).map(id).sorted().toList());
    }

    @Test
    void sessionChangesReachSubscribersOnlyAfterCommit() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var loginResponse = login(loginId);
        var headers = bearer(loginResponse);
        String sessionPath = api("POST", "/api/learning/sessions", MATH_SUBJECT, headers)
            .headers().firstValue("Location").orElseThrow();
        var sessionId = UUID.fromString(sessionPath.substring(sessionPath.lastIndexOf('/') + 1));
        var message = (java.util.function.Function<String, ConversationMessage>) content ->
            new ConversationMessage(1L, ConversationMessage.Role.STUDENT, content);
        var transactions = new TransactionTemplate(transactionManager);

        try (var subscription = new LearningSubscription(sessionPath, JsonPath.read(loginResponse.body(),
            "$.accessToken"))) {
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("subscribed");
            transactions.executeWithoutResult(status -> {
                sessionChanges.messageSaved(sessionId, message.apply("롤백된 변경"));
                status.setRollbackOnly();
            });
            transactions.executeWithoutResult(status ->
                sessionChanges.messageSaved(sessionId, message.apply("커밋된 변경")));
            assertThat(JsonPath.<List<String>>read(subscription.next().toString(), "$.messages[*].content"))
                .containsExactly("커밋된 변경");
        }
        assertThatThrownBy(() -> sessionChanges.messageSaved(sessionId, message.apply("트랜잭션 밖")))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void parentMessagesJoinTheTimelineWithoutChangingLearning() throws Exception {
        String loginId = newLoginId();
        String studentId = JsonPath.read(createStudent(loginId, "ELEMENTARY", 6, "math", "korean").body(),
            "$.studentId");
        var loginResponse = login(loginId);
        var studentHeaders = bearer(loginResponse);
        var parentHeaders = sharedParent();
        String sessionPath = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"math\"}", studentHeaders)
            .headers().firstValue("Location").orElseThrow();
        String sessionId = sessionPath.substring(sessionPath.lastIndexOf('/') + 1);
        String parentMessages = "/api/parent/students/" + studentId + "/sessions/" + sessionId + "/messages";
        String hint = "{\"messageText\":\"  먼저 나누는 수를 살펴봐.  \"}";
        var question = api("POST", sessionPath + "/messages/student", "{\"messageText\":\"30 / 5?\"}", studentHeaders);
        int questionId = JsonPath.read(question.body(), "$.messageId");

        var enteredAi = new CountDownLatch(1);
        var completeAi = new CountDownLatch(1);
        doAnswer(invocation -> {
            enteredAi.countDown();
            assertThat(completeAi.await(15, TimeUnit.SECONDS)).isTrue();
            return "나누는 수가 몇인지 볼까?";
        }).when(hintGeneratorPort).generateHint(any());
        try (var subscription = new LearningSubscription(sessionPath, JsonPath.read(loginResponse.body(),
                "$.accessToken"));
             var executor = Executors.newFixedThreadPool(2)) {
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("subscribed");
            var reply = executor.submit(() -> api("POST", sessionPath + "/messages/" + questionId + "/reply", "",
                studentHeaders));
            HttpResponse<String> sent;
            try {
                assertThat(enteredAi.await(5, TimeUnit.SECONDS)).isTrue();
                // 답변을 기다리는 동안에도 세션을 조회할 수 있다.
                assertThat(executor.submit(() -> api("GET", sessionPath, "", studentHeaders)).get(5, TimeUnit.SECONDS)
                    .statusCode()).isEqualTo(200);
                // 학생의 AI 호출이 끝나기 전에 부모 메시지가 저장되고 학생 구독에 전달된다.
                sent = executor.submit(() -> api("POST", parentMessages, hint, parentHeaders)).get(5, TimeUnit.SECONDS);
                assertThat(sent.statusCode()).as(sent.body()).isEqualTo(201);
                assertThat(JsonPath.<String>read(sent.body(), "$.type")).isEqualTo("PARENT_MESSAGE");
                assertThat(JsonPath.<String>read(sent.body(), "$.role")).isEqualTo("PARENT");
                assertThat(JsonPath.<String>read(sent.body(), "$.content")).isEqualTo("먼저 나누는 수를 살펴봐.");
                assertThat(JsonPath.<List<String>>read(subscription.next().toString(), "$.messages[*].type"))
                    .containsExactly("PARENT_MESSAGE");
            } finally {
                completeAi.countDown();
            }
            var replied = reply.get(10, TimeUnit.SECONDS);
            assertThat(replied.statusCode()).as(replied.body()).isEqualTo(200);
            assertThat(JsonPath.<Integer>read(replied.body(), "$.input.messageId")).isEqualTo(questionId);
        }
        assertThat(JsonPath.<List<String>>read(api("GET", sessionPath + "/history", "", studentHeaders).body(),
            "$[*].type")).containsExactly("PROBLEM", "PARENT_MESSAGE", "TUTOR_MESSAGE");

        // 부모 메시지는 학습 상태와 활동 시각을 바꾸지 않고, 그 뒤 학생 질문의 답변 대상과 AI 문맥에서도 빠진다.
        var before = api("GET", sessionPath, "", studentHeaders).body();
        Instant activityBefore = lastActivityAt(UUID.fromString(sessionId));
        var stored = api("POST", sessionPath + "/messages/student", "{\"messageText\":\"힌트 주세요\"}",
            studentHeaders);
        int hintRequestId = JsonPath.read(stored.body(), "$.messageId");
        activityBefore = lastActivityAt(UUID.fromString(sessionId));
        assertThat(api("POST", parentMessages, "{\"messageText\":\"천천히 해도 돼.\"}", parentHeaders).statusCode())
            .isEqualTo(201);
        assertThat(lastActivityAt(UUID.fromString(sessionId))).isEqualTo(activityBefore);
        assertThat(JsonPath.<String>read(api("GET", sessionPath, "", studentHeaders).body(), "$.learningSession.state"))
            .isEqualTo(JsonPath.<String>read(before, "$.learningSession.state"));
        reset(hintGeneratorPort);
        var hintReply = api("POST", sessionPath + "/messages/" + hintRequestId + "/reply", "", studentHeaders);
        assertThat(hintReply.statusCode()).as(hintReply.body()).isEqualTo(200);
        var contexts = ArgumentCaptor.forClass(TutorContext.class);
        verify(hintGeneratorPort).generateHint(contexts.capture());
        assertThat(contexts.getValue().history()).isNotEmpty()
            .noneMatch(message -> message.role() == ConversationMessage.Role.PARENT);

        // 입력 검사, 사용 중지 과목, 다른 부모·학생 역할.
        assertThat(api("POST", parentMessages, "{\"messageText\":\"  \"}", parentHeaders).statusCode())
            .isEqualTo(400);
        assertThat(api("POST", parentMessages, "{\"messageText\":\"" + "가".repeat(4_001) + "\"}", parentHeaders)
            .statusCode()).isEqualTo(400);
        String koreanPath = api("POST", "/api/learning/sessions", "{\"subjectCode\":\"korean\"}", studentHeaders)
            .headers().firstValue("Location").orElseThrow();
        String koreanMessages = "/api/parent/students/" + studentId + "/sessions/"
            + koreanPath.substring(koreanPath.lastIndexOf('/') + 1) + "/messages";
        setKoreanSubjectEnabled(false);
        try {
            var disabled = api("POST", koreanMessages, hint, parentHeaders);
            assertThat(disabled.statusCode()).isEqualTo(409);
            assertThat(JsonPath.<String>read(disabled.body(), "$.code")).isEqualTo("SUBJECT_DISABLED");
        } finally {
            setKoreanSubjectEnabled(true);
        }
        String otherParentLoginId = newLoginId();
        assertThat(registerAccount(otherParentLoginId).statusCode()).isEqualTo(201);
        assertThat(api("POST", parentMessages, hint, bearer(login(otherParentLoginId))).statusCode()).isEqualTo(404);
        assertThat(api("POST", parentMessages, hint, studentHeaders).statusCode()).isEqualTo(403);

        // 문제를 마친 뒤에도 설명을 남길 수 있고 완료 상태는 그대로다.
        assertThat(finish(sessionPath, studentHeaders).statusCode()).isEqualTo(200);
        var afterCompletion = api("POST", parentMessages, "{\"messageText\":\"왜 6으로 나눴는지 다시 보자.\"}",
            parentHeaders);
        assertThat(afterCompletion.statusCode()).as(afterCompletion.body()).isEqualTo(201);
        assertThat(JsonPath.<String>read(api("GET", sessionPath, "", studentHeaders).body(), "$.learningSession.state"))
            .isEqualTo("COMPLETED");
        assertThat(JsonPath.<List<String>>read(api("GET", sessionPath + "/history?latest=true", "", studentHeaders)
            .body(), "$[*].content")).last().isEqualTo("왜 6으로 나눴는지 다시 보자.");

        // 학생이 읽은 메시지까지만 읽음으로 바뀌고 학습 활동 시각은 그대로다.
        activityBefore = lastActivityAt(UUID.fromString(sessionId));
        int lastParentMessageId = JsonPath.read(afterCompletion.body(), "$.messageId");
        String readPath = sessionPath + "/read";
        assertThat(unreadParentMessages(sessionPath, studentHeaders)).isEqualTo(3);
        assertThat(api("PUT", readPath, "{\"messageId\":" + (lastParentMessageId - 1) + "}", studentHeaders)
            .statusCode()).isEqualTo(204);
        assertThat(unreadParentMessages(sessionPath, studentHeaders)).isEqualTo(1);
        assertThat(api("PUT", readPath, "{\"messageId\":" + lastParentMessageId + "}", studentHeaders).statusCode())
            .isEqualTo(204);
        assertThat(unreadParentMessages(sessionPath, studentHeaders)).isZero();
        assertThat(JsonPath.<List<Integer>>read(api("GET", "/api/learning/sessions", "", studentHeaders).body(),
            "$[*].unreadParentMessages")).containsOnly(0);
        assertThat(lastActivityAt(UUID.fromString(sessionId))).isEqualTo(activityBefore);
        String lastRead = "{\"messageId\":" + lastParentMessageId + "}";
        assertThat(api("PUT", readPath, "{}", studentHeaders).statusCode()).isEqualTo(400);
        assertThat(api("PUT", readPath, lastRead, parentHeaders).statusCode()).isEqualTo(403);
        assertThat(api("PUT", readPath, lastRead, sharedStudent()).statusCode()).isEqualTo(404);
    }

    @Test
    void concurrentRepliesToTheSameQuestionSaveOneAnswer() throws Exception {
        String loginId = newLoginId();
        register(loginId);
        var headers = bearer(login(loginId));
        String sessionPath = api("POST", "/api/learning/sessions", MATH_SUBJECT, headers)
            .headers().firstValue("Location").orElseThrow();
        int questionId = JsonPath.read(api("POST", sessionPath + "/messages/student",
            "{\"messageText\":\"30 / 5?\"}", headers).body(), "$.messageId");
        var enteredAi = new CountDownLatch(1);
        var completeAi = new CountDownLatch(1);
        doAnswer(invocation -> {
            enteredAi.countDown();
            assertThat(completeAi.await(15, TimeUnit.SECONDS)).isTrue();
            return "나누는 수가 몇인지 볼까?";
        }).when(hintGeneratorPort).generateHint(any());
        String replyPath = sessionPath + "/messages/" + questionId + "/reply";
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> api("POST", replyPath, "", headers));
            assertThat(enteredAi.await(5, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> api("POST", replyPath, "", headers));
            completeAi.countDown();
            var statuses = List.of(first.get(10, TimeUnit.SECONDS).statusCode(),
                second.get(10, TimeUnit.SECONDS).statusCode());
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            completeAi.countDown();
        }
        assertThat(JsonPath.<List<String>>read(api("GET", sessionPath + "/history", "", headers).body(),
            "$[*].role")).containsExactly("STUDENT", "TUTOR");
    }

    private static List<String> subjectCodes(HttpResponse<String> subjects) {
        assertThat(subjects.statusCode()).isEqualTo(200);
        return JsonPath.read(subjects.body(), "$[*].subjectCode");
    }

    private void setKoreanSubjectVisible(boolean visible) throws Exception {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("update learning_subject set visible = ? where code = 'korean'")) {
            statement.setBoolean(1, visible);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    @Test
    void everyApplicationTableHasNonNullableAuditColumnsWithExpectedTypes() throws Exception {
        try (var connection = dataSource.getConnection(); var auditColumnStatement = connection.createStatement();
             var missingAuditColumnRows = auditColumnStatement.executeQuery("""
                 select application_table.table_name
                 from information_schema.tables application_table
                 left join information_schema.columns audit_column
                   on audit_column.table_schema = application_table.table_schema
                   and audit_column.table_name = application_table.table_name
                   and audit_column.is_nullable = 'NO'
                   and (
                       (lower(audit_column.column_name) in ('created_at', 'updated_at')
                           and lower(audit_column.data_type) = 'timestamp with time zone')
                       or (lower(audit_column.column_name) in ('created_by', 'updated_by')
                           and lower(audit_column.data_type) = 'character varying'
                           and audit_column.character_maximum_length = 255)
                   )
                 where application_table.table_schema = current_schema
                   and application_table.table_type = 'BASE TABLE'
                   and lower(application_table.table_name) <> 'flyway_schema_history'
                 group by application_table.table_name
                 having count(audit_column.column_name) <> 4
                 """)) {
            var tablesMissingAuditColumns = new java.util.ArrayList<String>();
            while (missingAuditColumnRows.next()) {
                tablesMissingAuditColumns.add(missingAuditColumnRows.getString("table_name"));
            }
            assertThat(tablesMissingAuditColumns).isEmpty();
        }
    }

    @Test
    void restrictsSubjectSelectionToTheAccountsSchoolLevel() throws Exception {
        try (var connection = dataSource.getConnection(); var subjectSetupStatement = connection.createStatement()) {
            subjectSetupStatement.executeUpdate("""
                insert into learning_subject (code, name, visible, display_order)
                values ('high_physics', '물리학', true, 30)
                """);
            subjectSetupStatement.executeUpdate("""
                insert into learning_subject_school_level (school_level, subject_code)
                values ('HIGH', 'high_physics')
                """);
            try (var subjectMappingAuditRow = subjectSetupStatement.executeQuery("""
                select created_at, created_by, updated_at, updated_by
                from learning_subject_school_level
                where school_level = 'HIGH' and subject_code = 'high_physics'
                """)) {
                assertThat(subjectMappingAuditRow.next()).isTrue();
                assertThat(subjectMappingAuditRow.getTimestamp("created_at")).isNotNull();
                assertThat(subjectMappingAuditRow.getTimestamp("updated_at"))
                    .isEqualTo(subjectMappingAuditRow.getTimestamp("created_at"));
                assertThat(subjectMappingAuditRow.getString("created_by")).isEqualTo("system");
                assertThat(subjectMappingAuditRow.getString("updated_by")).isEqualTo("system");
            }
        }

        String loginId = newLoginId();
        createStudent(loginId, "HIGH", 1, "high_physics");
        var highSchoolAuthorizationHeaders = bearer(login(loginId));
        String subjectsPath = "/api/learning/subjects";
        assertThat(api("GET", subjectsPath, "", highSchoolAuthorizationHeaders).body()).contains("high_physics");
        assertThat(request("GET", subjectsPath, null, "").body()).doesNotContain("high_physics");

        String sessionsPath = "/api/learning/sessions";
        String createSessionRequestBody = "{\"subjectCode\":\"high_physics\"}";
        var created = api("POST", sessionsPath, createSessionRequestBody, highSchoolAuthorizationHeaders);
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(request("POST", sessionsPath, "application/json", createSessionRequestBody).statusCode())
            .isEqualTo(409);

        String sessionPath = created.headers().firstValue("Location").orElseThrow();
        var response = sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}",
            highSchoolAuthorizationHeaders);
        assertThat(response.statusCode()).isEqualTo(200);
        var classification = ArgumentCaptor.forClass(TutorContext.class);
        verify(chatTutorPort).classify(any(), classification.capture());
        var hint = ArgumentCaptor.forClass(TutorContext.class);
        verify(hintGeneratorPort).generateHint(hint.capture());
        var expected = new StudentSchooling(SchoolLevel.HIGH, 1);
        assertThat(classification.getValue().studentSchooling()).isEqualTo(expected);
        assertThat(hint.getValue().studentSchooling()).isEqualTo(expected);

        doReturn("풀이를 읽어 볼게.").when(speechTranscriptionPort).transcribe(any(), any(), eq(expected));
        String audio = "--audio-test\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"answer.wav\"\r\n"
            + "Content-Type: audio/wav\r\n\r\ntest-audio\r\n--audio-test--\r\n";
        String transcriptionsPath = sessionPath + "/transcriptions";
        String contentType = "multipart/form-data; boundary=audio-test";
        var transcription = request("POST", transcriptionsPath, contentType, audio, highSchoolAuthorizationHeaders);
        assertThat(transcription.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(transcription.body(), "$.messageText")).isEqualTo("풀이를 읽어 볼게.");
        assertThat(request("POST", transcriptionsPath, contentType, audio).statusCode()).isEqualTo(404);
        verify(speechTranscriptionPort).transcribe("recording.wav", "test-audio".getBytes(UTF_8), expected);
    }

    @Test
    void deletesSessionWithProblemsHintsAttemptsAndHistory() throws Exception {
        String sessionsPath = "/api/learning/sessions";
        String sessionPath = request("POST", sessionsPath, "application/json", MATH_SUBJECT).headers().firstValue("Location").orElseThrow();
        String otherSessionPath = request("POST", sessionsPath, "application/json", MATH_SUBJECT).headers().firstValue("Location")
            .orElseThrow();

        for (String messageText : List.of("60 * 20 은?", "12", "힌트 주세요", "8 * 3?")) {
            var sendMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"" + messageText + "\"}");
            assertThat(sendMessageResponse.statusCode()).isEqualTo(200);
        }
        assertThat(problems(sessionPath)).hasSize(2);

        assertThat(request("DELETE", sessionPath, null, "").statusCode()).isEqualTo(204);
        assertThat(problems(sessionPath)).isEmpty();
        assertThat(request("GET", sessionPath, null, "").statusCode()).isEqualTo(404);
        assertThat(request("DELETE", sessionPath, null, "").statusCode()).isEqualTo(404);
        assertThat(request("GET", otherSessionPath, null, "").statusCode()).isEqualTo(200);
    }

    @Test
    void learningCorsAllowsConfiguredFrontendOnly() throws Exception {
        var sessionsUri = URI.create("http://127.0.0.1:" + port + "/api/learning/sessions");
        try (var client = HttpClient.newHttpClient()) {
            var sessionCorsPreflightRequestBuilder = HttpRequest.newBuilder(sessionsUri)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody());
            var allowedPreflightResponse = client.send(sessionCorsPreflightRequestBuilder.copy()
                .header("Origin", "http://localhost:5173").build(),
                HttpResponse.BodyHandlers.discarding());
            assertThat(allowedPreflightResponse.statusCode()).isEqualTo(200);
            assertThat(allowedPreflightResponse.headers().firstValue("Access-Control-Allow-Origin"))
                .contains("http://localhost:5173");

            var deniedPreflightResponse = client.send(
                sessionCorsPreflightRequestBuilder.header("Origin", "http://localhost:5174").build(),
                HttpResponse.BodyHandlers.discarding());
            assertThat(deniedPreflightResponse.statusCode()).isEqualTo(403);
        }
    }

    @Test
    void correctProductAndEndRequestsCloseTheCurrentProblem() throws Exception {
        for (String completionMessageText : new String[] {"1200", "답이 이미 나온거 같아요", "아뇨 괜찮아요"}) {
            var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
            String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"60 * 20 은?\"}").body())
                .contains("SOLVING");
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"12\"}").body())
                .contains("SOLVING");
            var completeProblemMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"" + completionMessageText + "\"}");
            assertThat(completeProblemMessageResponse.statusCode()).isEqualTo(200);
            assertThat(completeProblemMessageResponse.body()).contains("COMPLETED",
                completionMessageText.equals("1200") ? "정답이야! 이 문제를 다 풀었어." : "여기서 마칠게.");
            assertThat(problems(sessionPath)).extracting(problem -> problem.state().name())
                .containsExactly("COMPLETED");
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"8 * 3?\"}").body())
                .contains("SOLVING");
        }
    }

    @Test
    void acceptsTheCorrectVerdictWithPunctuationOnly() throws Exception {
        String sessionPath = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT)
            .headers().firstValue("Location").orElseThrow();
        sendMessage(sessionPath, "{\"messageText\":\"60 * 20 은?\"}");

        doReturn("CORRECT가 되려면 한 번 더 계산해 보자.").when(answerEvaluatorPort).evaluate(any());
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"12\"}").body()).contains("SOLVING");
        doReturn("**Correct.**").when(answerEvaluatorPort).evaluate(any());
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"13\"}").body())
            .contains("COMPLETED", "정답이야!").doesNotContain("Correct");
    }

    @Test
    void photoConfirmationAttemptsHintsAndHistory() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        assertThat(createSessionResponse.statusCode()).isEqualTo(201);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        var uploadPhotoResponse = uploadPhoto(sessionPath);
        assertThat(uploadPhotoResponse.statusCode()).isEqualTo(200);
        assertThat(uploadPhotoResponse.body()).contains("REVIEWING_PROBLEM");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"8 - 3?\"}")
            .body())
            .contains("SOLVING", "알고 있는 숫자");
        assertThat(request("GET", sessionPath, null, "").body()).contains("8 - 3?");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"5\"}")
            .statusCode())
            .isEqualTo(200);
        var firstHintMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}");
        var secondHintMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}");
        assertThat(firstHintMessageResponse.body()).contains("알고 있는 숫자");
        assertThat(secondHintMessageResponse.body()).contains("그림으로");
        assertThat(request("GET", sessionPath + "/history?limit=7", null, "").body())
            .containsSubsequence("STUDENT", "5", "TUTOR", "STUDENT", "힌트 주세요", "TUTOR");
        assertThat(finish(sessionPath).body()).contains("COMPLETED");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}").body())
            .contains("COMPLETED", "이 문제는 다 마쳤어.");
    }

    @Test
    void confirmingPhotoReturnsAndSavesFirstHint() throws Exception {
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = created.headers().firstValue("Location").orElseThrow();
        var uploaded = uploadPhoto(sessionPath);
        Number problemId = JsonPath.read(uploaded.body(), "$.problem.problemId");
        var beforeConfirmation = request("GET", sessionPath + "/history", null, "");
        assertThat(JsonPath.<Number>read(beforeConfirmation.body(), "$[0].problemId")).isEqualTo(problemId);

        Number problemMessageId = JsonPath.read(beforeConfirmation.body(), "$[0].messageId");
        var confirmation = request("POST", sessionPath + "/messages/student", "application/json",
            "{\"messageText\":\"맞아요\"}");
        assertThat(confirmation.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Number>read(confirmation.body(), "$.messageId")).isEqualTo(problemMessageId);
        assertThat(JsonPath.<String>read(confirmation.body(), "$.type")).isEqualTo("PROBLEM");

        var confirmed = request("POST", sessionPath + "/messages/" + problemMessageId + "/reply", null, "");
        assertThat(confirmed.statusCode()).isEqualTo(200);
        assertThat(confirmed.body()).contains("SOLVING", "알고 있는 숫자");
        var afterConfirmation = request("GET", sessionPath + "/history", null, "");
        assertThat(JsonPath.<Number>read(afterConfirmation.body(), "$[0].problemId")).isEqualTo(problemId);
        assertThat(JsonPath.<List<String>>read(afterConfirmation.body(), "$[*].type"))
            .containsExactly("PROBLEM", "TUTOR_MESSAGE");
        assertThat(JsonPath.<Integer>read(confirmed.body(), "$.learningSession.hintCount")).isEqualTo(1);
        assertThat(learningRepository.findProblemHints(problemId.longValue())).singleElement()
            .satisfies(hint -> assertThat(hint.content()).contains("알고 있는 숫자"));
        byte[] saved = getImage(sessionPath + "/problems/" + problemId + "/image", "image/jpeg");
        String statement = JsonPath.read(uploaded.body(), "$.problem.statement");
        var firstHint = ArgumentCaptor.forClass(TutorContext.class);
        verify(hintGeneratorPort).generateHint(firstHint.capture());
        assertThat(firstHint.getValue().problem()).isEqualTo(statement);
        assertThat(firstHint.getValue().problemImage().bytes()).isEqualTo(saved);

        var followUp = sendMessage(sessionPath, "{\"messageText\":\"그림을 어떻게 읽어?\"}");
        assertThat(followUp.statusCode()).isEqualTo(200);
        var question = ArgumentCaptor.forClass(TutorContext.class);
        verify(chatTutorPort).answerQuestion(question.capture());
        assertThat(question.getValue().problem()).isEqualTo(statement);
        assertThat(question.getValue().problemImage().mediaType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(question.getValue().problemImage().bytes()).isEqualTo(saved);

    }

    @Test
    void textQuestionStartsSolvingWithoutPhoto() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        assertThat(createSessionResponse.statusCode()).isEqualTo(201);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertThat(sendMessage(sessionPath, "{\"messageText\":\" \"}").statusCode()).isEqualTo(400);
        var submitProblemResponse = sendMessage(sessionPath, "{\"messageText\":\"24 / 6?\"}");
        assertThat(submitProblemResponse.statusCode()).isEqualTo(200);
        assertThat(submitProblemResponse.body()).contains("SOLVING", "24 / 6?");
        assertThat(request("GET", sessionPath, null, "").body()).contains("24 / 6?");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}")
            .statusCode()).isEqualTo(200);
        var nextSubmitProblemResponse = sendMessage(sessionPath, "{\"messageText\":\"36 / 9?\"}");
        assertThat(nextSubmitProblemResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(nextSubmitProblemResponse.body(), "$.learningSession.hintCount")).isZero();
    }

    @Test
    void startsNewProblemsInTheSameChatAndKeepsEarlierProgress() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertThat(sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}").statusCode())
            .isEqualTo(200);
        var firstHintMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}");
        assertThat(firstHintMessageResponse.statusCode()).isEqualTo(200);
        var secondProblemMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"42 / 7?\"}");
        assertThat(secondProblemMessageResponse.statusCode()).isEqualTo(200);
        assertThat(secondProblemMessageResponse.body()).contains("알고 있는 숫자");
        assertThat(JsonPath.<Integer>read(secondProblemMessageResponse.body(), "$.learningSession.hintCount")).isZero();
        assertThat(finish(sessionPath).body()).contains("COMPLETED");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}").body())
            .contains("COMPLETED", "이 문제는 다 마쳤어.");

        var uploadPhotoResponse = uploadPhoto(sessionPath);
        assertThat(uploadPhotoResponse.statusCode()).isEqualTo(200);
        assertThat(uploadPhotoResponse.body()).contains("REVIEWING_PROBLEM");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"네\"}")
            .statusCode()).isEqualTo(200);
        assertThat(finish(sessionPath).statusCode()).isEqualTo(200);
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"15 / 3?\"}").statusCode())
            .isEqualTo(200);

        var problems = problems(sessionPath);
        assertThat(problems).extracting(problem -> problem.state().name())
            .containsExactly("SOLVING", "COMPLETED", "COMPLETED", "SOLVING");
        assertThat(problems).extracting(Problem::hintCount).containsExactly(1, 0, 1, 0);
        assertThat(request("GET", sessionPath + "/history", null, "").body())
            .containsSubsequence("30 / 5?", "힌트 주세요", "42 / 7?", "15 / 3?");

        var missingProblemMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"아까 130 / 5 문제로 돌아가자\"}");
        assertThat(missingProblemMessageResponse.body()).contains("어떤 문제로 돌아갈까?");
        assertThat(JsonPath.<String>read(request("GET", sessionPath, null, "").body(), "$.problem.statement"))
            .isEqualTo("15 / 3?");
        var selectProblemMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"아까 30 ÷ 5 문제로 돌아가자\"}");
        assertThat(selectProblemMessageResponse.statusCode()).isEqualTo(200);
        assertThat(selectProblemMessageResponse.body()).contains("이전 문제로 돌아왔어");
        assertThat(JsonPath.<Integer>read(selectProblemMessageResponse.body(), "$.learningSession.hintCount"))
            .isEqualTo(1);
        assertThat(JsonPath.<String>read(request("GET", sessionPath, null, "").body(), "$.problem.statement"))
            .isEqualTo("30 / 5?");
        var resumedHintMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}");
        assertThat(JsonPath.<Integer>read(resumedHintMessageResponse.body(), "$.learningSession.hintCount"))
            .isEqualTo(2);
        assertThat(problems(sessionPath)).extracting(Problem::hintCount).containsExactly(2, 0, 1, 0);

        var firstProblemHints = learningRepository.findProblemHints(problems.getFirst().problemId());
        assertThat(firstProblemHints).extracting(ProblemHint::hintNumber).containsExactly(1, 2);
        assertThat(firstProblemHints).extracting(ProblemHint::content).containsExactly(
            JsonPath.<String>read(firstHintMessageResponse.body(), "$.reply.content"),
            JsonPath.<String>read(resumedHintMessageResponse.body(), "$.reply.content"));
        assertThat(learningRepository.findProblemHints(problems.getLast().problemId())).isEmpty();
    }

    @Test
    void returnsToTheLatestOtherProblemWhenSeveralMatch() throws Exception {
        String sessionPath = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT)
            .headers().firstValue("Location").orElseThrow();
        for (String statement : List.of("30 / 5?", "30 / 5?", "42 / 7?", "30 / 5?")) {
            assertThat(sendMessage(sessionPath, "{\"messageText\":\"" + statement + "\"}").statusCode()).isEqualTo(200);
        }
        var problems = problems(sessionPath);

        var returned = sendMessage(sessionPath, "{\"messageText\":\"아까 30 / 5 문제로 돌아가자\"}");

        assertThat(returned.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(returned.body(), "$.reply.content")).contains("이전 문제로 돌아왔어", "“30 / 5?”");
        assertThat(JsonPath.<Number>read(request("GET", sessionPath, null, "").body(), "$.problem.problemId")
            .longValue()).isEqualTo(problems.get(1).problemId());
    }

    @Test
    void subscriptionsAnnounceAssignmentChanges() throws Exception {
        String loginId = newLoginId();
        String studentId = JsonPath.read(register(loginId).body(), "$.studentId");
        var loginResponse = login(loginId);
        var headers = bearer(loginResponse);
        String sessionPath = api("POST", "/api/learning/sessions", MATH_SUBJECT, headers)
            .headers().firstValue("Location").orElseThrow();
        try (var subscription = new LearningSubscription(sessionPath, JsonPath.read(loginResponse.body(),
            "$.accessToken"))) {
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("subscribed");
            assertThat(assignSubjects(studentId, sharedParent()).statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(subscription.next().toString(), "$.type")).isEqualTo("changed");
            assertThat(JsonPath.<Boolean>read(api("GET", sessionPath, "", headers).body(),
                "$.learningSession.subjectPermitted")).isFalse();
        }
    }

    @Test
    void restoresMissingProblemBeforeEvaluatingAnAttempt() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        String problemStatement = "30 / 5 의 답이 궁금해요.";
        String openProblemMessageRequestBody = "{\"messageText\":\"%s\"}".formatted(problemStatement);
        String attemptMessageRequestBody = "{\"messageText\":\"5에 6을 곱하면 30이 되요.\"}";
        assertThat(sendMessage(sessionPath, openProblemMessageRequestBody)
            .statusCode()).isEqualTo(200);
        var getSessionResponse = request("GET", sessionPath, null, "");
        assertThat(JsonPath.<String>read(getSessionResponse.body(), "$.learningSession.state")).isEqualTo("SOLVING");
        assertThat(JsonPath.<String>read(getSessionResponse.body(), "$.problem.statement"))
            .isEqualTo("30 / 5 의 답이 궁금해요.");
        deleteProblemRow(sessionPath);

        var rejectedAttemptMessageResponse = sendMessage(sessionPath, attemptMessageRequestBody);
        assertThat(rejectedAttemptMessageResponse.statusCode()).isEqualTo(409);
        assertThat(rejectedAttemptMessageResponse.body()).contains("원래 문제를 다시 등록");

        assertThat(sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}").statusCode()).isEqualTo(200);
        var evaluatedAttemptMessageResponse = sendMessage(sessionPath, attemptMessageRequestBody);
        assertThat(evaluatedAttemptMessageResponse.statusCode()).isEqualTo(200);
        assertThat(evaluatedAttemptMessageResponse.body()).contains("어떤 방법으로");
    }

    @Test
    void cannotConfirmWithoutAPersistedProblem() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        assertThat(uploadPhoto(sessionPath).statusCode()).isEqualTo(200);
        deleteProblemRow(sessionPath);

        assertThat(sendMessage(sessionPath, "{\"messageText\":\"네\"}")
            .statusCode())
            .isEqualTo(409);
        var getSessionResponse = request("GET", sessionPath, null, "");
        assertThat(JsonPath.<String>read(getSessionResponse.body(), "$.learningSession.state"))
            .isEqualTo("REVIEWING_PROBLEM");
    }

    @Test
    void rollsBackProblemAndStateWhenOpeningReplyFails() throws Exception {
        doThrow(new IllegalStateException("test model failure")).when(hintGeneratorPort).generateHint(any());
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertThat(sendMessage(sessionPath, "{\"messageText\":\"30 / 5?\"}")
            .statusCode())
            .isEqualTo(502);
        var getSessionResponse = request("GET", sessionPath, null, "");
        assertThat(JsonPath.<String>read(getSessionResponse.body(), "$.learningSession.state"))
            .isEqualTo("AWAITING_QUESTION");
        assertThat(JsonPath.<Object>read(getSessionResponse.body(), "$.problem")).isNull();
    }

    private void deleteProblemRow(String sessionPath) throws Exception {
        UUID sessionId = UUID.fromString(sessionPath.substring(sessionPath.lastIndexOf('/') + 1));
        try (var connection = dataSource.getConnection();
             var sessionProblemsDelete = connection.prepareStatement("delete from problem where session_id = ?")) {
            sessionProblemsDelete.setObject(1, sessionId);
            assertThat(sessionProblemsDelete.executeUpdate()).isEqualTo(1);
        }
    }

    @Test
    void tutorReceivesTheLatestTwelveEarlierMessagesInOrder() throws Exception {
        doReturn(Intent.UNCLEAR).when(chatTutorPort).classify(any(), any());
        var priorMessages = IntStream.rangeClosed(1, 13).mapToObj(index -> "이전 메시지 " + index).toList();
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = created.headers().firstValue("Location").orElseThrow();
        for (String message : priorMessages) {
            var saved = request("POST", sessionPath + "/messages/student", "application/json",
                "{\"messageText\":\"%s\"}".formatted(message));
            assertThat(saved.statusCode()).isEqualTo(200);
        }
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"지금 보낸 메시지\"}").statusCode()).isEqualTo(200);

        var context = ArgumentCaptor.forClass(TutorContext.class);
        verify(chatTutorPort).classify(any(), context.capture());
        assertThat(context.getValue().input()).isEqualTo("지금 보낸 메시지");
        assertThat(context.getValue().history()).extracting(ConversationMessage::content)
            .containsExactlyElementsOf(priorMessages.subList(1, 13));
    }

    @Test
    void pagesConversationHistoryBackwardFromTheLatestMessages() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        UUID sessionId = UUID.fromString(sessionPath.substring(sessionPath.lastIndexOf('/') + 1));
        try (var connection = dataSource.getConnection();
             var conversationMessageInsert = connection.prepareStatement("""
                 insert into conversation_message(session_id, role, content)
                 values (?, 'STUDENT', ?)
                 """)) {
            for (int index = 0; index < 55; index++) {
                conversationMessageInsert.setObject(1, sessionId);
                conversationMessageInsert.setString(2, "message-%02d".formatted(index));
                conversationMessageInsert.addBatch();
            }
            assertThat(conversationMessageInsert.executeBatch()).hasSize(55);
        }

        var latestHistoryResponse = request("GET", sessionPath + "/history?offset=0&limit=50&latest=true", null, "");
        List<String> latestMessages = JsonPath.read(latestHistoryResponse.body(), "$[*].content");
        assertThat(latestMessages).hasSize(50);
        assertThat(latestMessages.getFirst()).isEqualTo("message-05");
        assertThat(latestMessages.getLast()).isEqualTo("message-54");
        Number oldestVisibleMessageId = JsonPath.read(latestHistoryResponse.body(), "$[0].messageId");

        try (var connection = dataSource.getConnection();
             var conversationMessageInsert = connection.prepareStatement("""
                 insert into conversation_message(session_id, role, content)
                 values (?, 'STUDENT', 'message-added-between-pages')
                 """)) {
            conversationMessageInsert.setObject(1, sessionId);
            assertThat(conversationMessageInsert.executeUpdate()).isEqualTo(1);
        }

        var previousHistoryResponse = request("GET", sessionPath + "/history?limit=50&latest=true&beforeMessageId="
            + oldestVisibleMessageId.longValue(), null, "");
        List<String> previousMessages = JsonPath.read(previousHistoryResponse.body(), "$[*].content");
        assertThat(previousMessages).containsExactly(
            "message-00", "message-01", "message-02", "message-03", "message-04");
    }

    @Test
    void pagesConversationHistoryByOffsetInBothDirections() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();
        UUID sessionId = UUID.fromString(sessionPath.substring(sessionPath.lastIndexOf('/') + 1));
        var allMessages = IntStream.range(0, 55).mapToObj("message-%02d"::formatted).toList();
        try (var connection = dataSource.getConnection();
             var conversationMessageInsert = connection.prepareStatement("""
                 insert into conversation_message(session_id, role, content)
                 values (?, 'STUDENT', ?)
                 """)) {
            for (String message : allMessages) {
                conversationMessageInsert.setObject(1, sessionId);
                conversationMessageInsert.setString(2, message);
                conversationMessageInsert.addBatch();
            }
            assertThat(conversationMessageInsert.executeBatch()).hasSize(55);
        }

        List<String> firstPage = historyContents(sessionPath + "/history?offset=0&limit=50");
        List<String> nextPage = historyContents(sessionPath + "/history?offset=50&limit=50");
        assertThat(firstPage).containsExactlyElementsOf(allMessages.subList(0, 50));
        assertThat(nextPage).containsExactlyElementsOf(allMessages.subList(50, 55));
        assertThat(historyContents(sessionPath + "/history?offset=55&limit=50")).isEmpty();

        List<String> latestPage = historyContents(sessionPath + "/history?offset=0&limit=50&latest=true");
        List<String> olderPage = historyContents(sessionPath + "/history?offset=50&limit=50&latest=true");
        assertThat(latestPage).containsExactlyElementsOf(allMessages.subList(5, 55));
        assertThat(olderPage).containsExactlyElementsOf(allMessages.subList(0, 5));
        assertThat(historyContents(sessionPath + "/history?offset=55&limit=50&latest=true")).isEmpty();
    }

    private List<String> historyContents(String path) throws Exception {
        var response = request("GET", path, null, "");
        assertThat(response.statusCode()).isEqualTo(200);
        return JsonPath.read(response.body(), "$[*].content");
    }

    @Test
    void chatRoutesMessagesWithoutAnActionField() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertThat(sendMessage(sessionPath, "{\"messageText\":\"안녕하세요\"}").body())
            .contains("AWAITING_QUESTION", "어떤 문제");
        var openProblemMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"30 / 5 의 답이 궁금해요.\"}");
        assertThat(openProblemMessageResponse.body()).contains("SOLVING", "구해야 하는 것은 무엇일까?");
        assertThat(JsonPath.<Integer>read(openProblemMessageResponse.body(), "$.learningSession.hintCount")).isZero();
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"왜 5로 나눠요?\"}").body())
            .contains("어느 풀이 단계");
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"6\"}").body())
            .contains("어떤 방법으로");
        var explanationMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"5에 6을 곱하면 30이야\"}");
        assertThat(explanationMessageResponse.statusCode()).isEqualTo(200);
        assertThat(explanationMessageResponse.body()).contains("SOLVING", "어떤 방법으로");
        var hintMessageResponse = sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}");
        assertThat(hintMessageResponse.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(hintMessageResponse.body(), "$.learningSession.hintCount")).isEqualTo(1);
        assertThat(request("GET", sessionPath + "/history", null, "").body())
            .containsSubsequence("안녕하세요", "30 / 5 의 답이 궁금해요.", "왜 5로 나눠요?", "6",
                "5에 6을 곱하면 30이야", "힌트 주세요");

        finish(sessionPath);
        assertThat(sendMessage(sessionPath, "{\"messageText\":\"힌트 주세요\"}").body())
            .contains("COMPLETED", "이 문제는 다 마쳤어.");
    }

    @Test
    void transcriptionValidatesAudioAndNormalizesSpokenArithmetic() throws Exception {
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String path = created.headers().firstValue("Location").orElseThrow() + "/transcriptions";
        doReturn("  사십 더하기 사를 풀고 싶어.  ", "   ").when(speechTranscriptionPort).transcribe(any(), any(), any());

        var normalized = transcribeAudio(path, "answer.M4A", "test-audio");
        assertThat(normalized.statusCode()).isEqualTo(200);
        assertThat(normalized.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(JsonPath.<String>read(normalized.body(), "$.messageText")).isEqualTo("40 + 4를 풀고 싶어.");
        verify(speechTranscriptionPort).transcribe(eq("recording.m4a"), any(), any());

        assertProblem(transcribeAudio(path, "answer.wav", "   "), 422, "음성을 인식하지 못했습니다.");
        assertProblem(transcribeAudio(path, "answer.wav", ""), 400, "녹음 파일을 첨부해 주세요.");
        assertProblem(transcribeAudio(path, "answer.aac", "test-audio"), 415, "지원하는 녹음 파일 형식을 사용해 주세요.");
        assertProblem(transcribeAudio(path, "answer", "test-audio"), 415, "지원하는 녹음 파일 형식을 사용해 주세요.");
        verify(speechTranscriptionPort, times(2)).transcribe(any(), any(), any());
    }

    private HttpResponse<String> transcribeAudio(String path, String filename, String content) throws Exception {
        String audio = "--audio-test\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"" + filename
            + "\"\r\nContent-Type: application/octet-stream\r\n\r\n" + content + "\r\n--audio-test--\r\n";
        return request("POST", path, "multipart/form-data; boundary=audio-test", audio);
    }

    private static void assertProblem(HttpResponse<String> response, int status, String detail) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo(detail);
    }

    @Test
    void enforcesLengthBoundariesForPhotoReadingAndSpeechTranscription() throws Exception {
        String maximumText = "가".repeat(4_000);
        String overlongText = maximumText + "가";
        doReturn(new ProblemAnalysisResult.Read(maximumText), new ProblemAnalysisResult.Read(overlongText))
            .when(problemAnalyzerPort).readProblem(any(), any(), any());
        doReturn(maximumText, overlongText).when(speechTranscriptionPort).transcribe(any(), any(), any());
        var created = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = created.headers().firstValue("Location").orElseThrow();

        var acceptedPhoto = uploadPhoto(sessionPath);
        assertThat(acceptedPhoto.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(acceptedPhoto.body(), "$.problem.statement")).isEqualTo(maximumText);
        var rejectedPhoto = uploadPhoto(sessionPath);
        assertThat(rejectedPhoto.statusCode()).isEqualTo(422);
        assertThat(JsonPath.<String>read(rejectedPhoto.body(), "$.detail"))
            .isEqualTo("문제가 선명하게 보이는 사진을 올려 주세요.");

        String audio = "--audio-test\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"answer.wav\"\r\n"
            + "Content-Type: audio/wav\r\n\r\ntest-audio\r\n--audio-test--\r\n";
        String path = sessionPath + "/transcriptions";
        String contentType = "multipart/form-data; boundary=audio-test";
        var acceptedSpeech = request("POST", path, contentType, audio);
        assertThat(acceptedSpeech.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(acceptedSpeech.body(), "$.messageText")).isEqualTo(maximumText);
        var rejectedSpeech = request("POST", path, contentType, audio);
        assertThat(rejectedSpeech.statusCode()).isEqualTo(422);
        assertThat(JsonPath.<String>read(rejectedSpeech.body(), "$.detail"))
            .isEqualTo("인식된 텍스트가 너무 깁니다. 짧게 녹음해 주세요.");
    }

    @Test
    void unreadablePhotoReturnsUnprocessableContentWithOriginalMessage() throws Exception {
        doReturn(ProblemAnalysisResult.Failure.UNREADABLE).when(problemAnalyzerPort).readProblem(any(), any(), any());
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        assertThat(createSessionResponse.statusCode()).isEqualTo(201);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        var uploadPhotoResponse = uploadPhoto(sessionPath);

        assertThat(uploadPhotoResponse.statusCode()).isEqualTo(422);
        assertThat(JsonPath.<String>read(uploadPhotoResponse.body(), "$.detail"))
            .isEqualTo("문제가 선명하게 보이는 사진을 올려 주세요.");
        assertThat(problems(sessionPath)).isEmpty();
        assertThat(request("GET", sessionPath + "/history", null, "").body()).isEqualTo("[]");
    }

    @Test
    void missingSessionReturnsNotFoundWithOriginalMessage() throws Exception {
        var getSessionResponse = request("GET", "/api/learning/sessions/" + UUID.randomUUID(), null, "");

        assertThat(getSessionResponse.statusCode()).isEqualTo(404);
        assertThat(JsonPath.<String>read(getSessionResponse.body(), "$.detail"))
            .isEqualTo("학습 세션을 찾을 수 없습니다.");
    }

    @Test
    void failedAiCallReturnsBadGatewayWithOriginalMessage() throws Exception {
        doThrow(new IllegalStateException("AI unavailable")).when(problemAnalyzerPort).readProblem(any(), any(), any());

        assertPhotoUploadBadGateway("AI 응답을 받지 못했습니다.");
    }

    @Test
    void blankAiResponseReturnsBadGatewayWithOriginalMessage() throws Exception {
        doReturn(ProblemAnalysisResult.Failure.EMPTY_RESPONSE)
            .when(problemAnalyzerPort).readProblem(any(), any(), any());

        assertPhotoUploadBadGateway("AI 응답이 비어 있습니다.");
    }

    private void assertPhotoUploadBadGateway(String message) throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        assertThat(createSessionResponse.statusCode()).isEqualTo(201);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        var uploadPhotoResponse = uploadPhoto(sessionPath);

        assertThat(uploadPhotoResponse.statusCode()).isEqualTo(502);
        assertThat(JsonPath.<String>read(uploadPhotoResponse.body(), "$.detail")).isEqualTo(message);
    }

    @Test
    void convertsHeicAndHeifUploadsBeforeProblemAnalysis() throws Exception {
        byte[] heic;
        try (var photo = Objects.requireNonNull(getClass().getResourceAsStream("/photos/rotated.heic"))) {
            heic = photo.readAllBytes();
        }
        byte[] heif = heic.clone();
        var fileTypeBox = ByteBuffer.wrap(heif);
        int fileTypeBoxSize = fileTypeBox.getInt(0);
        fileTypeBox.putInt(8, 0x6d696631); // mif1
        // Compatible brands follow the minor version and stay inside the ftyp box.
        for (int offset = 16; offset < fileTypeBoxSize; offset += Integer.BYTES) {
            if (fileTypeBox.getInt(offset) == 0x68656963) { // heic
                fileTypeBox.putInt(offset, 0x68656978); // heix
            }
        }

        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        var heicUpload = uploadPhoto(sessionPath, "exercise.heic", "image/heic", heic);
        String heicImagePath = imagePath(sessionPath, heicUpload);
        byte[] storedHeic = getImage(heicImagePath, "image/jpeg");
        var heifUpload = uploadPhoto(sessionPath, "exercise.heif", "image/heif", heif);
        String heifImagePath = imagePath(sessionPath, heifUpload);
        byte[] storedHeif = getImage(heifImagePath, "image/jpeg");
        var jpegBytes = ArgumentCaptor.forClass(byte[].class);
        verify(problemAnalyzerPort, times(2)).readProblem(eq(MediaType.IMAGE_JPEG), jpegBytes.capture(), any());
        assertThat(storedHeic).isEqualTo(jpegBytes.getAllValues().get(0));
        assertThat(storedHeif).isEqualTo(jpegBytes.getAllValues().get(1));
        assertThat(jpegBytes.getAllValues()).allSatisfy(bytes ->
            assertThat(bytes).startsWith((byte) 0xff, (byte) 0xd8, (byte) 0xff));
    }

    @Test
    void rejectsEmptyAndUnsupportedPhotosBeforeProblemAnalysis() throws Exception {
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertProblem(uploadPhoto(sessionPath, "empty.jpg", "image/jpeg", new byte[0]), 400, "사진을 첨부해 주세요.");
        assertProblem(uploadPhoto(sessionPath, "exercise.gif", "image/gif", "GIF89a".getBytes(ISO_8859_1)), 415,
            "JPEG, PNG, HEIC 또는 HEIF 사진을 올려 주세요.");
        verifyNoInteractions(problemAnalyzerPort);
    }

    @Test
    void rejectsMalformedHeifBeforeProblemAnalysis() throws Exception {
        byte[] heif = "\0\0\0\24ftypmif1\0\0\0\0heix".getBytes(ISO_8859_1);
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        assertThat(uploadPhoto(sessionPath, "broken.heif", "image/heif", heif).statusCode()).isEqualTo(422);
        verifyNoInteractions(problemAnalyzerPort);
    }

    @Test
    void keepsJpegJpgAndPngUploadsOnTheExistingPath() throws Exception {
        byte[] jpeg = JPEG;
        byte[] png = PNG;
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        String jpgPath = imagePath(sessionPath, uploadPhoto(sessionPath, "exercise.jpg", "image/jpeg", jpeg));
        assertThat(getImage(jpgPath, "image/jpeg")).isEqualTo(jpeg);
        String jpegPath = imagePath(sessionPath, uploadPhoto(sessionPath, "exercise.jpeg", "image/jpeg", jpeg));
        assertThat(getImage(jpegPath, "image/jpeg")).isEqualTo(jpeg);
        String pngPath = imagePath(sessionPath, uploadPhoto(sessionPath, "exercise.png", "image/png", png));
        assertThat(pngPath).isEqualTo(jpgPath);
        assertThat(getImage(pngPath, "image/png")).isEqualTo(png);

        String loginId = newLoginId();
        assertThat(register(loginId).statusCode()).isEqualTo(201);
        assertThat(api("GET", pngPath, "", bearer(login(loginId))).statusCode()).isEqualTo(404);
        assertThat(request("GET", pngPath, null, "", Map.of()).statusCode()).isEqualTo(401);
        assertThat(request("DELETE", sessionPath, null, "").statusCode()).isEqualTo(204);
        assertThat(request("GET", pngPath, null, "").statusCode()).isEqualTo(404);
        verifyNoInteractions(openizeHeifConverter);
        verify(problemAnalyzerPort, times(2)).readProblem(eq(MediaType.IMAGE_JPEG), eq(jpeg), any());
        verify(problemAnalyzerPort).readProblem(eq(MediaType.IMAGE_PNG), eq(png), any());
    }

    @Test
    void problemImageFilesFollowTheDatabaseTransaction() throws Exception {
        byte[] jpeg = JPEG;
        byte[] png = PNG;
        var existingFiles = storedImageFiles();
        var createSessionResponse = request("POST", "/api/learning/sessions", "application/json", MATH_SUBJECT);
        String sessionPath = createSessionResponse.headers().firstValue("Location").orElseThrow();

        String imagePath = imagePath(sessionPath, uploadPhoto(sessionPath, "exercise.jpg", "image/jpeg", jpeg));
        var firstFiles = newImageFiles(existingFiles);
        assertThat(firstFiles).hasSize(1);

        // 같은 문제의 사진을 바꾸면 커밋 후 이전 파일을 지운다.
        assertThat(imagePath(sessionPath, uploadPhoto(sessionPath, "exercise.png", "image/png", png)))
            .isEqualTo(imagePath);
        var replacedFiles = newImageFiles(existingFiles);
        assertThat(replacedFiles).hasSize(1).doesNotContainAnyElementsOf(firstFiles);

        // DB 작업이 롤백되면 새 파일을 지우고 기존 파일과 키를 유지한다.
        doThrow(new IllegalStateException("database unavailable"))
            .when(learningRepository).setImageKey(anyLong(), anyString());
        assertThat(uploadPhoto(sessionPath, "exercise.jpg", "image/jpeg", jpeg).statusCode()).isEqualTo(500);
        reset(learningRepository);
        assertThat(newImageFiles(existingFiles)).isEqualTo(replacedFiles);
        assertThat(getImage(imagePath, "image/png")).isEqualTo(png);

        // 사진을 읽지 못하면 파일을 저장하지 않는다.
        doReturn(ProblemAnalysisResult.Failure.UNREADABLE).when(problemAnalyzerPort).readProblem(any(), any(), any());
        assertThat(uploadPhoto(sessionPath, "unreadable.jpg", "image/jpeg", jpeg).statusCode()).isEqualTo(422);
        assertThat(newImageFiles(existingFiles)).isEqualTo(replacedFiles);

        // 세션을 지우면 커밋 후 세션의 파일을 지운다.
        assertThat(request("DELETE", sessionPath, null, "").statusCode()).isEqualTo(204);
        assertThat(newImageFiles(existingFiles)).isEmpty();
    }

    /** 세션의 문제를 등록 순서로 돌려준다. */
    private List<Problem> problems(String sessionPath) {
        return learningRepository.findProblems(
            UUID.fromString(sessionPath.substring(sessionPath.lastIndexOf('/') + 1)));
    }

    private Set<Path> storedImageFiles() throws Exception {
        try (var files = Files.walk(imageRoot)) {
            return files.filter(Files::isRegularFile).collect(Collectors.toSet());
        }
    }

    private Set<Path> newImageFiles(Set<Path> existingFiles) throws Exception {
        var files = new HashSet<>(storedImageFiles());
        files.removeAll(existingFiles);
        return files;
    }

    private String imagePath(String sessionPath, HttpResponse<String> upload) {
        assertThat(upload.statusCode()).isEqualTo(200);
        Number problemId = JsonPath.read(upload.body(), "$.problem.problemId");
        return sessionPath + "/problems/" + problemId + "/image";
    }

    private byte[] getImage(String path, String mediaType) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .header("Authorization", sharedStudent().get("Authorization")).GET().build();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type")).contains(mediaType);
            assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
            return response.body();
        }
    }

    private HttpResponse<String> uploadPhoto(String sessionPath) throws Exception {
        return uploadPhoto(sessionPath, "exercise.jpg", "image/jpeg", JPEG);
    }

    private HttpResponse<String> uploadPhoto(String sessionPath, String filename, String mediaType, byte[] photo)
        throws Exception {
        String uploadPhotoRequestBody = "--photo-test\r\nContent-Disposition: form-data; name=\"photo\"; filename=\""
            + filename + "\"\r\n"
            + "Content-Type: " + mediaType + "\r\n\r\n" + new String(photo, ISO_8859_1)
            + "\r\n--photo-test--\r\n";
        return request("POST", sessionPath + "/photo", "multipart/form-data; boundary=photo-test",
            uploadPhotoRequestBody);
    }

    private HttpResponse<String> request(String method, String requestPath, String contentType, String requestBody)
        throws Exception {
        return request(method, requestPath, contentType, requestBody, sharedStudent());
    }

    private HttpResponse<String> request(String method, String requestPath, String contentType, String requestBody,
        Map<String, String> headers)
        throws Exception {
        var charset = contentType != null && contentType.startsWith("multipart/") ? ISO_8859_1 : UTF_8;
        var httpRequestBuilder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + requestPath))
            .method(method, HttpRequest.BodyPublishers.ofString(requestBody, charset));
        if (contentType != null) httpRequestBuilder.header("Content-Type", contentType);
        headers.forEach(httpRequestBuilder::header);
        try (var client = HttpClient.newHttpClient()) {
            return client.send(httpRequestBuilder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
