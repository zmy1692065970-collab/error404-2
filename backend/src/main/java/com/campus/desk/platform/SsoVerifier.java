package com.campus.desk.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 统一身份认证（SSO）适配位（SRS IF-01、ADR-02）。
 *
 * <p>配置 {@code campus.sso.verify-url} 后启用：向该地址 POST {@code {"ticket":"..."}}，
 * 期望返回 {@code {"username":"...","name":"...","kind":"STUDENT|STAFF","id":"..."}}；
 * 401/403/404 视为票据无效，超时或 5xx 返回 503。未配置时明确返回 503，
 * 不假装已接入真实认证（AS-01 未核实）。工作人员的角色与部门始终以本系统
 * {@code staff_account} 为准，不接受外部服务授予权限。</p>
 */
@Component
public class SsoVerifier {

    public record SsoIdentity(String id, String username, String name, String kind) {}

    private final ObjectMapper json;
    private final String verifyUrl;
    private final int timeoutMs;
    private final HttpClient client;

    SsoVerifier(ObjectMapper json, @Value("${campus.sso.verify-url:}") String verifyUrl,
                @Value("${campus.sso.timeout-ms:3000}") int timeoutMs) {
        this.json = json;
        this.verifyUrl = verifyUrl == null ? "" : verifyUrl.strip();
        this.timeoutMs = Math.max(500, timeoutMs);
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(this.timeoutMs))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public boolean configured() {
        return !verifyUrl.isEmpty();
    }

    /** @return 校验通过的身份；票据无效返回 null；服务不可用 / 超时抛 503。 */
    public SsoIdentity verify(String ticket) {
        if (verifyUrl.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "统一身份认证尚未配置（SRS AS-01 未核实）；请使用账号登录，或由管理员配置 campus.sso.verify-url");
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(verifyUrl))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json.writeValueAsString(Map.of("ticket", ticket)), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException | IOException badConfig) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证服务地址配置无效");
        }
        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 401 || response.statusCode() == 403 || response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() != 200) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证服务暂不可用，请稍后重试");
            }
            JsonNode body = json.readTree(response.body());
            String username = text(body, "username");
            if (username == null) {
                return null;
            }
            String kind = text(body, "kind");
            String normalizedKind = kind == null ? PlatformIdentity.KIND_STUDENT : kind.toUpperCase(java.util.Locale.ROOT);
            if (!PlatformIdentity.KIND_STUDENT.equals(normalizedKind) && !PlatformIdentity.KIND_STAFF.equals(normalizedKind)) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证返回的身份类型不受支持");
            }
            String id = text(body, "id");
            String name = text(body, "name");
            return new SsoIdentity(id == null ? username : id, username, name == null ? username : name,
                    normalizedKind);
        } catch (ResponseStatusException failure) {
            throw failure;
        } catch (HttpTimeoutException timeout) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证服务超时，请稍后重试");
        } catch (IOException | RuntimeException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证服务暂不可用，请稍后重试");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统一身份认证校验被中断，请稍后重试");
        }
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText("").strip();
        return value.isEmpty() ? null : value;
    }
}
