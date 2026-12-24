package com.campus.desk.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/** 成员 A：角色 / 部门管理接口与管理员保护（FR-01-05、PM-01）。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class PlatformAdminTest {

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private MockHttpSession staffLogin(String username, String password) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test void adminManagesStaffAccountsAndChangesTakeEffectOnNextRequest() throws Exception {
        MockHttpSession admin = staffLogin("admin01", "staff123");

        String listBody = api.perform(get("/api/v1/platform/staff").session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(listBody.contains("staff01"));
        assertTrue(listBody.contains("agent01"));
        api.perform(get("/api/v1/platform/staff/meta").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments[0]").value("教务处"))
                .andExpect(jsonPath("$.departments[3]").value("校园卡服务中心"));

        String username = "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Map<String, Object> create = new HashMap<>();
        create.put("username", username);
        create.put("name", "测试客服");
        create.put("role", "AGENT");
        create.put("departments", List.of("校园卡服务中心"));
        create.put("password", "temp-pass-123");
        create.put("enabled", true);
        var created = api.perform(post("/api/v1/platform/staff").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(create)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("AGENT"))
                .andExpect(jsonPath("$.departments[0]").value("校园卡服务中心"))
                .andReturn().getResponse();
        String id = json.readTree(created.getContentAsByteArray()).path("id").asText();
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='STAFF_ACCOUNT_CREATED' AND target_id=?",
                Integer.class, id));

        MockHttpSession agent = staffLogin(username, "temp-pass-123");
        api.perform(get("/api/v1/auth/me").session(agent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("AGENT"))
                .andExpect(jsonPath("$.departments[0]").value("校园卡服务中心"));

        // 调整部门与姓名：同一会话的下一个请求立即使用新范围
        Map<String, Object> update = new HashMap<>();
        update.put("name", "测试客服二");
        update.put("role", "AGENT");
        update.put("departments", List.of("教务处", "学生事务中心"));
        update.put("enabled", true);
        api.perform(put("/api/v1/platform/staff/" + id).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("测试客服二"))
                .andExpect(jsonPath("$.departments[0]").value("教务处"))
                .andExpect(jsonPath("$.departments[1]").value("学生事务中心"));
        api.perform(get("/api/v1/auth/me").session(agent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("测试客服二"))
                .andExpect(jsonPath("$.departments[0]").value("教务处"))
                .andExpect(jsonPath("$.departments[1]").value("学生事务中心"));
        assertTrue(db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='STAFF_ACCOUNT_UPDATED' AND target_id=?",
                Integer.class, id) >= 1);

        // 停用：现有会话立即失效
        Map<String, Object> disable = new HashMap<>();
        disable.put("enabled", false);
        api.perform(put("/api/v1/platform/staff/" + id).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(disable)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        api.perform(get("/api/v1/auth/me").session(agent)).andExpect(status().isUnauthorized());

        // 启用并改为知识维护：可以进入知识运营台
        Map<String, Object> promote = new HashMap<>();
        promote.put("role", "STAFF");
        promote.put("enabled", true);
        api.perform(put("/api/v1/platform/staff/" + id).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(promote)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andExpect(jsonPath("$.departments").isEmpty());
        MockHttpSession promoted = staffLogin(username, "temp-pass-123");
        api.perform(get("/api/v1/admin/knowledge").session(promoted)).andExpect(status().isOk());
    }

    @Test void validationAndAdminProtections() throws Exception {
        MockHttpSession admin = staffLogin("admin01", "staff123");

        Map<String, Object> weak = new HashMap<>();
        weak.put("username", "agent_weak");
        weak.put("name", "弱口令");
        weak.put("role", "AGENT");
        weak.put("departments", List.of("教务处"));
        weak.put("password", "123");
        api.perform(post("/api/v1/platform/staff").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(weak)))
                .andExpect(status().isBadRequest());

        Map<String, Object> noDept = new HashMap<>();
        noDept.put("username", "agent_nodept");
        noDept.put("name", "无部门客服");
        noDept.put("role", "AGENT");
        noDept.put("departments", List.of());
        noDept.put("password", "temp-pass-123");
        api.perform(post("/api/v1/platform/staff").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(noDept)))
                .andExpect(status().isBadRequest());

        Map<String, Object> badRole = new HashMap<>();
        badRole.put("username", "agent_badrole");
        badRole.put("name", "非法角色");
        badRole.put("role", "STUDENT");
        badRole.put("departments", List.of());
        badRole.put("password", "temp-pass-123");
        api.perform(post("/api/v1/platform/staff").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(badRole)))
                .andExpect(status().isBadRequest());

        Map<String, Object> duplicate = new HashMap<>();
        duplicate.put("username", "staff01");
        duplicate.put("name", "重复账号");
        duplicate.put("role", "STAFF");
        duplicate.put("departments", List.of());
        duplicate.put("password", "temp-pass-123");
        api.perform(post("/api/v1/platform/staff").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(duplicate)))
                .andExpect(status().isConflict());

        // 管理员不能停用 / 降级自己
        String adminId = db.queryForObject("SELECT id FROM staff_account WHERE username='admin01'", String.class);
        Map<String, Object> disableSelf = new HashMap<>();
        disableSelf.put("enabled", false);
        api.perform(put("/api/v1/platform/staff/" + adminId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(disableSelf)))
                .andExpect(status().isConflict());
        Map<String, Object> demoteSelf = new HashMap<>();
        demoteSelf.put("role", "STAFF");
        api.perform(put("/api/v1/platform/staff/" + adminId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(demoteSelf)))
                .andExpect(status().isConflict());
    }

    @Test void nonAdminCannotManageStaffAndDenialIsAudited() throws Exception {
        api.perform(get("/api/v1/platform/staff")).andExpect(status().isUnauthorized());
        api.perform(get("/api/v1/platform/staff").session(staffLogin("staff01", "staff123")))
                .andExpect(status().isForbidden());
        api.perform(post("/api/v1/platform/staff").session(staffLogin("agent01", "staff123"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        assertTrue(db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='ACCESS_DENIED' AND target_type='STAFF_ADMIN'",
                Integer.class) >= 2);
    }

    @Test void adminOverviewAggregatesAccountsAndAuditWithoutGrantingOperations() throws Exception {
        api.perform(get("/api/v1/platform/overview")).andExpect(status().isUnauthorized());
        api.perform(get("/api/v1/platform/overview").session(staffLogin("staff01", "staff123")))
                .andExpect(status().isForbidden());
        api.perform(get("/api/v1/platform/overview").session(staffLogin("agent01", "staff123")))
                .andExpect(status().isForbidden());

        MockHttpSession admin = staffLogin("admin01", "staff123");
        String body = api.perform(get("/api/v1/platform/overview").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generatedAt").isNotEmpty())
                .andExpect(jsonPath("$.staff.byRole.STAFF").isNumber())
                .andExpect(jsonPath("$.staff.byRole.AGENT").isNumber())
                .andExpect(jsonPath("$.staff.byRole.ADMIN").isNumber())
                .andExpect(jsonPath("$.staff.coverage.教务处").isNumber())
                .andExpect(jsonPath("$.audit.trend.length()").value(7))
                .andExpect(jsonPath("$.retentionDays").value(180))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var overview = json.readTree(body);
        long staffTotal = overview.path("staff").path("total").asLong();
        long enabled = overview.path("staff").path("enabled").asLong();
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM staff_account", Long.class), staffTotal);
        assertEquals(staffTotal - enabled, overview.path("staff").path("disabled").asLong());
        long roleSum = 0;
        var roleCounts = overview.path("staff").path("byRole").fields();
        while (roleCounts.hasNext()) roleSum += roleCounts.next().getValue().asLong();
        assertEquals(staffTotal, roleSum, "accounts are grouped by role");
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM student_account", Long.class),
                overview.path("students").asLong());
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM audit_event", Long.class),
                overview.path("audit").path("total").asLong());
        assertTrue(overview.path("staff").path("coverage").path("教务处").asLong() >= 1);
    }
}
