package com.aitutor;

import com.jayway.jsonpath.JsonPath;
import org.h2.tools.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class ServerIsolationTests {
    private static final String PASSWORD = "ExamplePassword42";
    private static final String LOGIN = "/api/auth/login";
    private static final String ME = "/api/auth/me";
    private static final String REGISTER = "/api/auth/register";
    private static final String REFRESH = "/api/auth/refresh";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String STUDENTS = "/api/parent/students";

    @TempDir
    Path directory;

    @Test
    void separateServerProcessesShareAccountsAndIsolateAuthentication() throws Exception {
        var database = Server.createTcpServer("-tcpPort", "0", "-tcpDaemon", "-ifNotExists",
            "-baseDir", directory.toString()).start();
        String jdbcUrl = "jdbc:h2:tcp://127.0.0.1:" + database.getPort() + "/shared;MODE=PostgreSQL";
        try {
            migrateDatabase(jdbcUrl);
            verifyServerIsolation(jdbcUrl);
        } finally {
            database.stop();
        }
    }

    private void verifyServerIsolation(String jdbcUrl) throws Exception {
        try (var client = HttpClient.newHttpClient();
             var learning = RunningApp.start(directory, "learning", jdbcUrl,
                 "--aitutor.auth.jwt-key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=")) {
            String parentId = "test_parent";
            String adminId = "test_operator";
            assertThat(post(client, learning, REGISTER, registration(parentId)).statusCode()).isEqualTo(201);
            assertThat(post(client, learning, REGISTER, registration(adminId)).statusCode()).isEqualTo(201);
            assignAdminRole(jdbcUrl, adminId);

            try (var admin = RunningApp.start(directory, "admin", jdbcUrl,
                "--aitutor.admin.auth.jwt-key=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=")) {
                assertThat(learning.process.pid()).isNotEqualTo(admin.process.pid());
                assertThat(learning.process.isAlive()).isTrue();
                assertCredentialedPreflight(client, learning, REGISTER);
                assertCredentialedPreflight(client, learning, STUDENTS);
                assertCredentialedPreflight(client, admin, LOGIN);
                assertCredentialedPreflight(client, admin, "/api/admin/subjects");
                assertThat(post(client, learning, LOGIN, credentials(adminId)).statusCode()).isEqualTo(401);
                assertThat(post(client, admin, LOGIN, credentials(parentId)).statusCode()).isEqualTo(401);

                var parentLogin = post(client, learning, LOGIN, credentials(parentId));
                var adminLogin = post(client, admin, LOGIN, credentials(adminId));
                String parentToken = accessToken(parentLogin);
                String adminToken = accessToken(adminLogin);
                assertThat(get(client, learning, ME, adminToken).statusCode()).isEqualTo(401);
                assertThat(get(client, admin, ME, parentToken).statusCode()).isEqualTo(401);

                var adminProfile = get(client, admin, ME, adminToken);
                assertThat(adminProfile.statusCode()).isEqualTo(200);
                assertThat(JsonPath.<String>read(adminProfile.body(), "$.role")).isEqualTo("ADMIN");
                assertThat(JsonPath.<Object>read(adminProfile.body(), "$.schoolLevel")).isNull();
                assertThat(get(client, admin, STUDENTS, adminToken).statusCode()).isEqualTo(403);
                assertThat(get(client, admin, "/api/learning/sessions", adminToken).statusCode()).isEqualTo(403);
                assertThat(request(client, admin, "POST", REGISTER, registration("unexpected_parent"),
                    bearer(adminToken)).statusCode()).isEqualTo(403);

                var student = request(client, learning, "POST", STUDENTS, """
                    {"loginId":"test_student","nickname":"learner","schoolLevel":"ELEMENTARY","grade":3,"password":"%s"}
                    """.formatted(PASSWORD), bearer(parentToken));
                assertThat(student.statusCode()).isEqualTo(201);
                String studentSubjects = STUDENTS + "/" + JsonPath.<String>read(student.body(), "$.studentId")
                    + "/subjects";
                String studentToken = accessToken(post(client, learning, LOGIN, credentials("test_student")));
                assertThat(get(client, learning, "/api/learning/subjects", studentToken).statusCode()).isEqualTo(200);
                assertThat(post(client, admin, LOGIN, credentials("test_student")).statusCode()).isEqualTo(401);
                assertThat(request(client, learning, "PUT", studentSubjects, "{\"subjectCodes\":[\"math\"]}",
                    bearer(parentToken)).statusCode()).isEqualTo(200);
                var session = request(client, learning, "POST", "/api/learning/sessions", "{\"subjectCode\":\"math\"}",
                    bearer(studentToken));
                assertThat(session.statusCode()).isEqualTo(201);
                String sessionPath = session.headers().firstValue("Location").orElseThrow();
                var socketUri = URI.create("ws://127.0.0.1:" + learning.port() + sessionPath + "/updates");
                var socket = client.newWebSocketBuilder().header("Origin", "http://localhost:21123")
                    .buildAsync(socketUri, new WebSocket.Listener() { }).get(5, TimeUnit.SECONDS);
                socket.abort();
                // 관리자 서버 토큰은 학습 서버의 구독 인증에서도 거부된다.
                var closed = new CompletableFuture<Integer>();
                var adminTokenSocket = client.newWebSocketBuilder().header("Origin", "http://localhost:21123")
                    .buildAsync(socketUri, new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                            closed.complete(statusCode);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
                adminTokenSocket.sendText(adminToken, true).get(5, TimeUnit.SECONDS);
                assertThat(closed.get(5, TimeUnit.SECONDS)).isEqualTo(4401);
                var adminSocketUri = URI.create("ws://127.0.0.1:" + admin.port() + sessionPath + "/updates");
                assertThatExceptionOfType(ExecutionException.class)
                    .isThrownBy(() -> client.newWebSocketBuilder().header("Authorization", "Bearer " + adminToken)
                        .buildAsync(adminSocketUri, new WebSocket.Listener() { }).get(5, TimeUnit.SECONDS))
                    .withCauseInstanceOf(WebSocketHandshakeException.class);

                verifySubjectCatalog(client, admin, learning, adminToken, studentToken, parentToken, studentSubjects);

                String parentRefresh = refreshBody(parentLogin);
                String adminRefresh = refreshBody(adminLogin);
                assertThat(post(client, learning, REFRESH, adminRefresh).statusCode()).isEqualTo(401);
                assertThat(post(client, admin, REFRESH, parentRefresh).statusCode()).isEqualTo(401);
                assertThat(post(client, learning, LOGOUT, adminRefresh).statusCode()).isEqualTo(204);
                assertThat(post(client, admin, LOGOUT, parentRefresh).statusCode()).isEqualTo(204);
                assertThat(post(client, learning, REFRESH, parentRefresh).statusCode()).isEqualTo(200);
                assertThat(post(client, admin, REFRESH, adminRefresh).statusCode()).isEqualTo(200);

                assertBrowserLoginCookie(client, learning, parentId, "XSRF-TOKEN", "aitutor_refresh");
                assertBrowserLoginCookie(client, admin, adminId, "AITUTOR_ADMIN_XSRF_TOKEN", "aitutor_admin_refresh");
            }
        }
    }

    private static void verifySubjectCatalog(HttpClient client, RunningApp admin, RunningApp learning,
                                             String adminToken, String studentToken, String parentToken,
                                             String studentSubjects) throws Exception {
        String catalog = "/api/admin/subjects";
        String subject = catalog + "/science";
        String subjects = "/api/learning/subjects";
        String sessions = "/api/learning/sessions";
        var adminHeaders = bearer(adminToken);
        var studentHeaders = bearer(studentToken);
        assertThat(get(client, admin, catalog, studentToken).statusCode()).isEqualTo(401);
        assertThat(JsonPath.<List<String>>read(get(client, admin, catalog, adminToken).body(), "$[*].subjectCode"))
            .containsExactly("math", "korean");

        String create = """
            {"subjectCode":"science","name":"  자연   과학  ","visible":true,"displayOrder":30,
             "schoolLevels":["ELEMENTARY"]}
            """;
        var created = request(client, admin, "POST", catalog, create, adminHeaders);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(JsonPath.<String>read(created.body(), "$.name")).isEqualTo("자연 과학");
        assertThat(JsonPath.<Boolean>read(created.body(), "$.enabled")).isTrue();
        assertThat(request(client, admin, "POST", catalog, create, adminHeaders).statusCode()).isEqualTo(409);
        assertThat(request(client, admin, "PATCH", catalog + "/unknown", "{\"enabled\":false}", adminHeaders)
            .statusCode()).isEqualTo(404);
        assertThat(request(client, admin, "PATCH", subject, "{\"displayOrder\":1.5}", adminHeaders)
            .statusCode()).isEqualTo(400);

        String selection = "{\"subjectCode\":\"science\"}";
        assertThat(request(client, learning, "POST", sessions, selection, studentHeaders).statusCode()).isEqualTo(409);
        var assigned = request(client, learning, "PUT", studentSubjects, "{\"subjectCodes\":[\"science\"]}",
            bearer(parentToken));
        assertThat(assigned.statusCode()).as(assigned.body()).isEqualTo(200);
        var started = request(client, learning, "POST", sessions, selection, studentHeaders);
        assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
        String session = started.headers().firstValue("Location").orElseThrow();
        assertThat(request(client, learning, "POST", session + "/messages/student", "{\"messageText\":\"2 + 2\"}",
            studentHeaders).statusCode()).isEqualTo(200);
        assertThat(request(client, admin, "PATCH", subject, "{\"visible\":false}", adminHeaders)
            .statusCode()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(get(client, learning, subjects, studentToken).body(), "$[*].subjectCode"))
            .doesNotContain("science");
        assertThat(JsonPath.<Boolean>read(get(client, learning, session, studentToken).body(),
            "$.learningSession.subjectEnabled")).isTrue();

        var disabled = request(client, admin, "PATCH", subject, "{\"visible\":true,\"enabled\":false}", adminHeaders);
        assertThat(disabled.statusCode()).as(disabled.body()).isEqualTo(200);
        assertThat(JsonPath.<List<Boolean>>read(get(client, learning, subjects, studentToken).body(),
            "$[?(@.subjectCode == 'science')].enabled")).containsExactly(false);
        assertThat(JsonPath.<Boolean>read(get(client, learning, session, studentToken).body(),
            "$.learningSession.subjectEnabled")).isFalse();
        assertThat(get(client, learning, session + "/history", studentToken).body()).contains("2 + 2");
        var blockedStart = request(client, learning, "POST", sessions, selection, studentHeaders);
        var blockedMessage = request(client, learning, "POST", session + "/messages/student",
            "{\"messageText\":\"4\"}", studentHeaders);
        for (var response : List.of(blockedStart, blockedMessage)) {
            assertThat(response.statusCode()).as(response.body()).isEqualTo(409);
            assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("SUBJECT_DISABLED");
            assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo("사용이 중지된 과목입니다.");
        }
        assertThat(request(client, learning, "PATCH", session, "{\"sessionTitle\":\"지난 학습\"}", studentHeaders)
            .statusCode()).isEqualTo(200);

        var restored = request(client, admin, "PATCH", subject,
            "{\"enabled\":true,\"schoolLevels\":[]}", adminHeaders);
        assertThat(restored.statusCode()).as(restored.body()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(restored.body(), "$.schoolLevels")).isEmpty();
        assertThat(JsonPath.<List<String>>read(get(client, learning, subjects, studentToken).body(), "$[*].subjectCode"))
            .doesNotContain("science");
        // 학교급 적용을 해제하면 지정은 남아 있어도 학습을 이어갈 수 없다.
        var unmapped = request(client, learning, "POST", session + "/messages/student",
            "{\"messageText\":\"4\"}", studentHeaders);
        assertThat(unmapped.statusCode()).as(unmapped.body()).isEqualTo(403);
        assertThat(JsonPath.<List<String>>read(get(client, learning, studentSubjects, parentToken).body(),
            "$.assignedSubjectCodes")).containsExactly("science");
        assertThat(get(client, learning, session + "/history", studentToken).statusCode()).isEqualTo(200);
    }

    private void migrateDatabase(String jdbcUrl) throws Exception {
        Path log = directory.resolve("db-migration.log");
        Process process = launch(directory, "db-migration", jdbcUrl, log);
        try {
            if (!process.waitFor(40, TimeUnit.SECONDS)) {
                throw new AssertionError("Database migration timed out:\n" + Files.readString(log));
            }
            assertThat(process.exitValue()).as("Database migration output:\n%s", Files.readString(log)).isZero();
        } finally {
            if (process.isAlive()) {
                RunningApp.stop(process);
            }
        }
    }

    private static Process launch(Path directory, String app, String jdbcUrl, Path log, String... options)
        throws Exception {
        String javaExecutable = ProcessHandle.current().info().command().orElseThrow();
        Path h2 = Path.of(Server.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String classpath = h2 + java.io.File.pathSeparator + System.getProperty("aitutor.test." + app + "-jar");
        var command = new ArrayList<>(List.of(javaExecutable, "-cp", classpath,
            "org.springframework.boot.loader.launch.JarLauncher",
            "--spring.datasource.url=" + jdbcUrl, "--spring.datasource.username=sa", "--spring.datasource.password="));
        command.addAll(List.of(options));
        return new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
            .redirectOutput(log.toFile()).start();
    }

    private static void assertCredentialedPreflight(HttpClient client, RunningApp app, String path) throws Exception {
        String origin = "http://localhost:21123";
        var response = request(client, app, "OPTIONS", path, null, Map.of(
            "Origin", origin, "Access-Control-Request-Method", "POST",
            "Access-Control-Request-Headers", "content-type,x-ai-tutor-web,x-xsrf-token"));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
        assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
    }

    private static void assignAdminRole(String jdbcUrl, String loginId) throws Exception {
        try (var connection = DriverManager.getConnection(jdbcUrl, "sa", "");
             var update = connection.prepareStatement("update user_account set role = 'ADMIN' where login_id = ?")) {
            update.setString(1, loginId);
            assertThat(update.executeUpdate()).isEqualTo(1);
        }
    }

    private static void assertBrowserLoginCookie(HttpClient client, RunningApp app, String loginId,
                                                 String csrfName, String refreshName) throws Exception {
        var csrf = request(client, app, "GET", "/api/auth/csrf", null, Map.of());
        String csrfCookie = csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertThat(csrfCookie).startsWith(csrfName + "=");
        String csrfHeader = JsonPath.read(csrf.body(), "$.headerName");
        String csrfToken = JsonPath.read(csrf.body(), "$.token");
        var login = request(client, app, "POST", LOGIN, credentials(loginId),
            Map.of("X-AI-Tutor-Web", "1", "Cookie", csrfCookie, csrfHeader, csrfToken));
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().firstValue("Set-Cookie").orElseThrow()).startsWith(refreshName + "=")
            .contains("HttpOnly");
    }

    private static HttpResponse<String> post(HttpClient client, RunningApp app, String path, String body)
        throws Exception {
        return request(client, app, "POST", path, body, Map.of());
    }

    private static HttpResponse<String> get(HttpClient client, RunningApp app, String path, String accessToken)
        throws Exception {
        return request(client, app, "GET", path, null, bearer(accessToken));
    }

    private static HttpResponse<String> request(HttpClient client, RunningApp app, String method, String path,
                                                String body, Map<String, String> headers) throws Exception {
        var request = HttpRequest.newBuilder(app.uri(path)).timeout(Duration.ofSeconds(10))
            .method(method, body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        headers.forEach(request::header);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String registration(String loginId) {
        return """
            {"loginId":"%s","nickname":"test account","password":"%s"}
            """.formatted(loginId, PASSWORD);
    }

    private static String credentials(String loginId) {
        return """
            {"loginId":"%s","password":"%s"}
            """.formatted(loginId, PASSWORD);
    }

    private static String accessToken(HttpResponse<String> login) {
        assertThat(login.statusCode()).isEqualTo(200);
        return JsonPath.read(login.body(), "$.accessToken");
    }

    private static String refreshBody(HttpResponse<String> login) {
        String token = JsonPath.read(login.body(), "$.refreshToken");
        return "{\"refreshToken\":\"%s\"}".formatted(token);
    }

    private static Map<String, String> bearer(String token) {
        return Map.of("Authorization", "Bearer " + token);
    }

    private record RunningApp(Process process, int port) implements AutoCloseable {
        private static final Pattern TOMCAT_PORT = Pattern.compile("Tomcat started on port (\\d+)");

        static RunningApp start(Path directory, String app, String jdbcUrl, String keyOption) throws Exception {
            Path log = directory.resolve(app + ".log");
            Process process = launch(directory, app, jdbcUrl, log,
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.profiles.active=local", "--ALLOW_ALL=true",
                "--aitutor.storage.root=" + directory.resolve("images"), keyOption);
            try {
                return new RunningApp(process, awaitPort(process, app, log));
            } catch (Exception | AssertionError failure) {
                stop(process);
                throw failure;
            }
        }

        private static int awaitPort(Process process, String app, Path log) throws IOException, InterruptedException {
            long deadline = System.nanoTime() + Duration.ofSeconds(40).toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                var port = TOMCAT_PORT.matcher(Files.readString(log));
                if (port.find()) {
                    return Integer.parseInt(port.group(1));
                }
                Thread.sleep(100);
            }
            throw new AssertionError(app + " did not start:\n" + Files.readString(log));
        }

        URI uri(String path) {
            return URI.create("http://127.0.0.1:" + port + path);
        }

        @Override
        public void close() throws InterruptedException {
            stop(process);
        }

        private static void stop(Process process) throws InterruptedException {
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }
}
