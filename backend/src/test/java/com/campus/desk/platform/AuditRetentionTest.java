package com.campus.desk.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员 A：审计保留清理（BR-16 候选 180 天，S4）与 SSO 未配置时的明确降级。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class AuditRetentionTest {

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired AuditRetentionService retention;

    private MockHttpSession staffLogin(String username) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void insertAudit(String action, int daysAgo, String actor) {
        db.update("""
                INSERT INTO audit_event(occurred_at, actor_name, actor_role, action, target_type, target_id,
                                        result, reason, request_id)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, Timestamp.valueOf(LocalDateTime.now().minusDays(daysAgo)), actor, "TEST",
                action, "TEST", null, "SUCCESS", "seed", "test-req-0001");
    }

    @Test void cleanupRemovesExpiredEventsAndKeepsRecent() {
        assertEquals(180, retention.retentionDays());
        insertAudit("OLD_TEST_EVENT", 200, "old-user");
        insertAudit("RECENT_TEST_EVENT", 10, "recent-user");

        int removed = retention.cleanup();

        assertTrue(removed >= 1);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='OLD_TEST_EVENT'",
                Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='RECENT_TEST_EVENT'",
                Integer.class));
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='AUDIT_RETENTION_CLEANED' AND actor_name='system'",
                Integer.class));
    }

    @Test void adminCanTriggerCleanupAndQueryByActorButOthersCannot() throws Exception {
        insertAudit("OLD_ADMIN_TEST_EVENT", 200, "old-user");
        MockHttpSession admin = staffLogin("admin01");

        api.perform(post("/api/v1/platform/audit-events/cleanup").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.retentionDays").value(180));

        api.perform(get("/api/v1/platform/audit-events").session(admin).param("actor", "系统管理员"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].actorName").value("系统管理员"));
        api.perform(get("/api/v1/platform/audit-events").session(admin).param("result", "DENIED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].result", org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("DENIED"))));

        api.perform(post("/api/v1/platform/audit-events/cleanup").session(staffLogin("staff01")))
                .andExpect(status().isForbidden());
        api.perform(post("/api/v1/platform/audit-events/cleanup")).andExpect(status().isUnauthorized());
    }

    @Test void ssoLoginWithoutConfigurationReturns503() throws Exception {
        api.perform(post("/api/v1/auth/sso/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticket\":\"any-ticket\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY-503"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("尚未配置")));
    }
}
