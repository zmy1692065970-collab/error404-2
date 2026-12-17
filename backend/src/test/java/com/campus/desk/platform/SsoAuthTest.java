package com.campus.desk.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 统一身份认证（SSO）适配位：用本地 HTTP 桩模拟学校验证服务，验证票据登录、权限边界与不可用降级。
 * 真实学校接口未核实（AS-01），因此这里只证明适配器行为，不声称已接入真实认证。
 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false",
        "campus.sso.timeout-ms=800"})
@AutoConfigureMockMvc
class SsoAuthTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpServer SSO;
    private static final int PORT;

    static {
        try {
            SSO = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SSO.createContext("/verify", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String ticket = "";
                try {
                    ticket = MAPPER.readTree(body).path("ticket").asText("");
                } catch (Exception ignored) {
                    // 非 JSON 按无效票据处理
                }
                int status;
                String response;
                switch (ticket) {
                    case "student-ticket" -> {
                        status = 200;
                        // 外部返回的 role 故意给 ADMIN，系统必须忽略它
                        response = "{\"username\":\"ssostudent\",\"name\":\"统一认证学生\",\"kind\":\"STUDENT\",\"role\":\"ADMIN\"}";
                    }
                    case "staff-ticket" -> {
                        status = 200;
                        response = "{\"username\":\"staff01\",\"kind\":\"STAFF\",\"role\":\"ADMIN\"}";
                    }
                    case "unknown-staff" -> {
                        status = 200;
                        response = "{\"username\":\"no_such_staff\",\"kind\":\"STAFF\"}";
                    }
                    case "slow" -> {
                        try {
                            Thread.sleep(1500);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                        status = 200;
                        response = "{\"username\":\"late\"}";
                    }
                    case "boom" -> {
                        status = 500;
                        response = "{\"error\":\"down\"}";
                    }
                    default -> {
                        status = 401;
                        response = "{\"error\":\"bad ticket\"}";
                    }
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                try {
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } catch (IOException ignored) {
                    // 客户端超时断开
                }
                exchange.close();
            });
            SSO.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable);
                thread.setDaemon(true);
                return thread;
            }));
            SSO.start();
            PORT = SSO.getAddress().getPort();
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    @DynamicPropertySource
    static void ssoProperties(DynamicPropertyRegistry registry) {
        registry.add("campus.sso.verify-url", () -> "http://127.0.0.1:" + PORT + "/verify");
    }

    @AfterAll
    static void stop() {
        if (SSO != null) {
            SSO.stop(0);
        }
    }

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test void ssoStudentTicketSignsInAndCreatesLocalMappingOnce() throws Exception {
        var first = api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"student-ticket\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("STUDENT"))
                .andExpect(jsonPath("$.username").value("ssostudent"))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) first.getRequest().getSession(false);
        api.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("STUDENT"));
        // 外部返回的 ADMIN 角色不会让 SSO 学生进入管理接口
        api.perform(get("/api/v1/platform/staff").session(session)).andExpect(status().isForbidden());

        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"student-ticket\"}"))
                .andExpect(status().isOk());
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM student_account WHERE username='ssostudent'", Integer.class));
    }

    @Test void ssoStaffUsesLocalRoleAndDepartments() throws Exception {
        var result = api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"staff-ticket\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("STAFF"))
                .andExpect(jsonPath("$.username").value("staff01"))
                // 以本系统 staff_account 为准：staff01 是知识维护，不是外部声称的管理员
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        api.perform(get("/api/v1/admin/knowledge").session(session)).andExpect(status().isOk());
        api.perform(get("/api/v1/platform/staff").session(session)).andExpect(status().isForbidden());
    }

    @Test void invalidTicketsSlowAndBrokenSsoAreRejected() throws Exception {
        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"not-good\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH-401"))
                .andExpect(jsonPath("$.message").value("统一身份认证票据无效或已过期"));
        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"\"}"))
                .andExpect(status().isUnauthorized());
        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"unknown-staff\"}"))
                .andExpect(status().isUnauthorized());
        assertTrue(db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='LOGIN_FAILED' AND actor_name='sso'",
                Integer.class) >= 2);

        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"boom\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY-503"));
        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"slow\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}
