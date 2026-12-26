package com.aitutor;

import com.jayway.jsonpath.JsonPath;
import com.aitutor.context.account.AccountService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ContextConfiguration(initializers = MigrateTestDatabase.class)
@SpringBootTest(classes = LearningApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
    "spring.datasource.url=jdbc:h2:mem:account-password;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "aitutor.auth.jwt-key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class AccountPasswordTests {
    private static final String OLD_PASSWORD = "ExamplePassword42";
    private static final String NEW_PASSWORD = "ExamplePassword73";
    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @Autowired
    DataSource dataSource;

    @Autowired
    AccountService accounts;

    @Test
    void registersParentAndNormalizesLoginId() throws Exception {
        String loginId = newLoginId();
        var registration = register(loginId.toUpperCase(Locale.ROOT), "12345678");
        assertThat(registration.statusCode()).isEqualTo(201);
        assertThat(JsonPath.<String>read(registration.body(), "$.loginId")).isEqualTo(loginId);
        assertThat(JsonPath.<String>read(registration.body(), "$.role")).isEqualTo("PARENT");
        assertThat(JsonPath.<Object>read(registration.body(), "$.schoolLevel")).isNull();
        assertThat(JsonPath.<Object>read(registration.body(), "$.grade")).isNull();
        for (String forbiddenField : List.of("\"role\":\"ADMIN\"", "\"schoolLevel\":null", "\"grade\":3")) {
            assertThat(post("/api/auth/register", """
                {"loginId":"%s","nickname":"parent","password":"ExamplePassword42",%s}
                """.formatted(newLoginId(), forbiddenField), null).statusCode()).isEqualTo(400);
        }
        assertThat(register(newLoginId(), OLD_PASSWORD).statusCode()).isEqualTo(201);
        assertThat(register(newLoginId(), "1234567").statusCode()).isEqualTo(400);
        assertThat(register(loginId, OLD_PASSWORD).statusCode()).isEqualTo(409);
        assertThat(login(loginId.toUpperCase(Locale.ROOT), "12345678").statusCode()).isEqualTo(200);
    }

    @Test
    void changesPasswordAndInvalidatesEverySession() throws Exception {
        String loginId = newLoginId();
        assertThat(register(loginId, OLD_PASSWORD).statusCode()).isEqualTo(201);
        var first = login(loginId, OLD_PASSWORD);
        var second = login(loginId, OLD_PASSWORD);
        String access = JsonPath.read(first.body(), "$.accessToken");
        String changePath = "/api/auth/password/change";
        assertThat(post(changePath, passwordChange("wrong-password"), access).statusCode()).isEqualTo(400);
        assertThat(post(changePath, passwordChange(OLD_PASSWORD), null).statusCode()).isEqualTo(401);
        assertThat(post(changePath, passwordChange(OLD_PASSWORD), access).statusCode()).isEqualTo(204);
        assertTokensRevoked(first);
        assertTokensRevoked(second);
        assertThat(login(loginId, OLD_PASSWORD).statusCode()).isEqualTo(401);
        assertThat(login(loginId, NEW_PASSWORD).statusCode()).isEqualTo(200);
    }

    @Test
    void operatorResetInvalidatesExistingCredentials() throws Exception {
        String loginId = newLoginId();
        assertThat(register(loginId, OLD_PASSWORD).statusCode()).isEqualTo(201);
        var original = login(loginId, OLD_PASSWORD);
        assertThat(accounts.resetPassword(loginId.toUpperCase(Locale.ROOT), NEW_PASSWORD)).isTrue();
        assertTokensRevoked(original);
        assertThat(login(loginId, OLD_PASSWORD).statusCode()).isEqualTo(401);
        assertThat(login(loginId, NEW_PASSWORD).statusCode()).isEqualTo(200);
        assertThat(accounts.resetPassword(newLoginId(), NEW_PASSWORD)).isFalse();
    }

    @Test
    void parentsManageOnlyTheirOwnStudentsAndResetTheirSessions() throws Exception {
        String parentId = newLoginId();
        String otherParentId = newLoginId();
        assertThat(register(parentId, OLD_PASSWORD).statusCode()).isEqualTo(201);
        assertThat(register(otherParentId, OLD_PASSWORD).statusCode()).isEqualTo(201);
        String parent = accessToken(login(parentId, OLD_PASSWORD));
        String otherParent = accessToken(login(otherParentId, OLD_PASSWORD));
        String students = "/api/parent/students";
        String studentLoginId = newLoginId();
        String creation = """
            {"loginId":"%s","nickname":"learner","schoolLevel":"ELEMENTARY","grade":6,"password":"%s"}
            """.formatted(studentLoginId, OLD_PASSWORD);
        assertThat(request("GET", students, null, null).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/api/learning/sessions", null, parent).statusCode()).isEqualTo(403);
        var created = post(students, creation, parent);
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(post(students, creation, otherParent).statusCode()).isEqualTo(409);
        String id = JsonPath.read(created.body(), "$.studentId");
        String studentPath = students + "/" + id;
        assertThat(JsonPath.<List<String>>read(request("GET", students, null, parent).body(), "$[*].studentId"))
            .containsExactly(id);
        assertThat(request("GET", students, null, otherParent).body()).isEqualTo("[]");

        assertThat(request("PATCH", studentPath, "{\"nickname\":\"updated\"}", otherParent).statusCode())
            .isEqualTo(404);
        assertThat(request("PATCH", studentPath, "{\"schoolLevel\":\"MIDDLE\"}", parent).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", studentPath, "{\"grade\":null}", parent).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", studentPath, "{\"role\":\"ADMIN\"}", parent).statusCode()).isEqualTo(400);
        var edited = request("PATCH", studentPath, "{\"schoolLevel\":\"MIDDLE\",\"grade\":1}", parent);
        assertThat(edited.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(edited.body(), "$.schoolLevel")).isEqualTo("MIDDLE");
        assertThat(request("PATCH", studentPath, "{\"nickname\":\"updated\"}", parent).statusCode()).isEqualTo(200);

        var studentLogin = login(studentLoginId, OLD_PASSWORD);
        String student = accessToken(studentLogin);
        var profile = request("GET", "/api/auth/me", null, student);
        assertThat(JsonPath.<String>read(profile.body(), "$.role")).isEqualTo("STUDENT");
        assertThat(JsonPath.<String>read(profile.body(), "$.nickname")).isEqualTo("updated");
        String claims = new String(Base64.getUrlDecoder().decode(student.split("\\.")[1]), StandardCharsets.UTF_8);
        assertThat(JsonPath.<java.util.Map<String, Object>>read(claims, "$"))
            .containsKeys("sub", "auth_version", "sid").doesNotContainKeys("role", "authorities");
        assertThat(request("GET", students, null, student).statusCode()).isEqualTo(403);
        assertThat(accounts.resetPassword(studentLoginId, NEW_PASSWORD)).isFalse();
        assertThat(post(studentPath + "/password/reset", "{\"newPassword\":\"%s\"}".formatted(NEW_PASSWORD),
            otherParent)
            .statusCode()).isEqualTo(404);
        assertThat(post(studentPath + "/password/reset", "{\"newPassword\":\"%s\"}".formatted(NEW_PASSWORD), parent)
            .statusCode()).isEqualTo(204);
        assertTokensRevoked(studentLogin);
        assertThat(login(studentLoginId, OLD_PASSWORD).statusCode()).isEqualTo(401);
        assertThat(login(studentLoginId, NEW_PASSWORD).statusCode()).isEqualTo(200);
    }

    private static String accessToken(HttpResponse<String> login) {
        assertThat(login.statusCode()).isEqualTo(200);
        return JsonPath.read(login.body(), "$.accessToken");
    }

    private void assertTokensRevoked(HttpResponse<String> login) throws Exception {
        String access = JsonPath.read(login.body(), "$.accessToken");
        String refresh = JsonPath.read(login.body(), "$.refreshToken");
        var profile = HttpRequest.newBuilder(uri("/api/auth/me"))
            .header("Authorization", "Bearer " + access).GET().build();
        assertThat(client.send(profile, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        assertThat(post("/api/auth/refresh", """
            {"refreshToken":"%s"}
            """.formatted(refresh), null).statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> register(String loginId, String password) throws Exception {
        return post("/api/auth/register", """
            {"loginId":"%s","nickname":"parent","password":"%s"}
            """.formatted(loginId, password), null);
    }

    private HttpResponse<String> login(String loginId, String password) throws Exception {
        return post("/api/auth/login", credentials(loginId, password), null);
    }

    private static String credentials(String loginId, String password) {
        return """
            {"loginId":"%s","password":"%s"}
            """.formatted(loginId, password);
    }

    private HttpResponse<String> post(String path, String body, String accessToken) throws Exception {
        return request("POST", path, body, accessToken);
    }

    private HttpResponse<String> request(String method, String path, String body, String accessToken) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).method(method,
            body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String passwordChange(String currentPassword) {
        return """
            {"currentPassword":"%s","newPassword":"%s"}
            """.formatted(currentPassword, NEW_PASSWORD);
    }

    private static String newLoginId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
