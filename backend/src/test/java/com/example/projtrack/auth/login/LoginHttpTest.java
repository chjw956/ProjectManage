package com.example.projtrack.auth.login;

import com.example.projtrack.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 서버(Tomcat)로 보는 상태 코드. MockMvc는 오류 전달(/error)을 하지 않아 놓친 것:
 * 보안 필터의 403이 /error로 전달될 때 다시 인증을 요구해 401로 바뀌면 안 된다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "auth.mode=fake")
@Import(TestcontainersConfiguration.class)
class LoginHttpTest {

    @LocalServerPort int port;
    final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    @Test
    @DisplayName("CSRF 토큰 없는 쓰기는 실제 서버에서도 403 (401로 바뀌지 않는다)")
    void csrfIs403() throws Exception {
        var res = send(req("/api/auth/login").header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"a\",\"password\":\"b\"}")));
        assertThat(res.statusCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("세션 없는 API는 401, 브라우저 로그인 창 헤더 없음")
    void unauthenticatedIs401() throws Exception {
        var res = send(req("/api/v1/me").GET());
        assertThat(res.statusCode()).isEqualTo(401);
        assertThat(res.headers().firstValue("WWW-Authenticate")).isEmpty();
    }
}
