package com.campus.desk.platform;

import com.campus.desk.TestStudents;
import com.campus.desk.TempStaff;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 成员 A 平台与权限：统一登录会话、角色隔离、部门范围、退出与审计（AC-01、AC-26）。
 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class PlatformAccessTest {

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private MockHttpSession staffLogin(String username) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test void staffLoginCreatesSessionWithRoleAndDepartments() throws Exception {
        var staff = staffLogin("staff01");
        api.perform(get("/api/v1/auth/me").session(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("STAFF"))
                .andExpect(jsonPath("$.username").value("staff01"))
                .andExpect(jsonPath("$.name").value("知识维护专员"))
                .andExpect(jsonPath("$.role").value("STAFF"))
                .andExpect(jsonPath("$.departments").isEmpty());

        api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", "agent01", "password", "staff123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("AGENT"))
                .andExpect(jsonPath("$.departments[0]").value("教务处"))
                .andExpect(jsonPath("$.departments[1]").value("学生事务中心"))
                .andExpect(jsonPath("$.departments[2]").value("后勤保障处"))
                .andExpect(jsonPath("$.departments[3]").value("校园卡服务中心"));
    }

    @Test void seedKeepsOneDemoAccountPerRoleAndRemovesOldSplits() {
        assertEquals(List.of("admin01", "agent01", "staff01"), db.queryForList(
                "SELECT username FROM staff_account WHERE id LIKE 'st-%' ORDER BY username", String.class));
        assertEquals(List.of("ADMIN", "AGENT", "STAFF"), db.queryForList(
                "SELECT role FROM staff_account WHERE id LIKE 'st-%' ORDER BY role", String.class));
        assertEquals(3, db.queryForObject(
                "SELECT COUNT(*) FROM staff_account WHERE id LIKE 'st-%' AND enabled=TRUE", Integer.class));
        assertEquals(0, db.queryForObject(
                "SELECT COUNT(*) FROM staff_account WHERE username IN ('staff02','agent02','agent03','agent04')", Integer.class));
        assertEquals(List.of("教务处", "学生事务中心", "后勤保障处", "校园卡服务中心"), PlatformSession.departments(
                db.queryForObject("SELECT departments FROM staff_account WHERE username='agent01'", String.class)));
    }

    @Test void wrongPasswordAndDisabledAccountAreRejectedAndAudited() throws Exception {
        api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", "staff01", "password", "wrong-password"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("账号或密码不正确"));
        assertTrue(db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='LOGIN_FAILED' AND actor_name='staff01'", Integer.class) >= 1);

        try {
            db.update("UPDATE staff_account SET enabled=FALSE WHERE username='staff01'");
            api.perform(post("/api/v1/auth/staff/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsBytes(Map.of("username", "staff01", "password", "staff123"))))
                    .andExpect(status().isUnauthorized());
        } finally {
            db.update("UPDATE staff_account SET enabled=TRUE WHERE username='staff01'");
        }
    }

    @Test void studentAndAgentCannotEnterKnowledgeAdminButStaffCan() throws Exception {
        // 未登录
        api.perform(get("/api/v1/admin/knowledge")).andExpect(status().isUnauthorized());

        // 学生：403 + 拒绝审计（按请求标识关联）
        var student = TestStudents.register(api);
        api.perform(get("/api/v1/admin/knowledge").session(student).header("X-Request-Id", "test-req-0001"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Request-Id", "test-req-0001"));
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='ACCESS_DENIED' AND result='DENIED' " +
                "AND target_type='KNOWLEDGE_ADMIN' AND request_id='test-req-0001'", Integer.class));

        // 人工客服：403（技术运营台不是客服的业务范围）
        api.perform(get("/api/v1/admin/knowledge").session(staffLogin("agent01")))
                .andExpect(status().isForbidden());

        // 知识维护工作人员：200
        api.perform(get("/api/v1/admin/knowledge").session(staffLogin("staff01")))
                .andExpect(status().isOk());
    }

    @Test void departmentScopeIsCheckedPerRequest() throws Exception {
        MockHttpSession agent = staffLogin("agent01");
        for (String department : List.of("教务处", "学生事务中心", "后勤保障处", "校园卡服务中心")) {
            PlatformIdentity identity = PlatformSession.requireDepartment(agent, department);
            assertEquals("agent01", identity.username());
        }

        MockHttpSession anonymous = new MockHttpSession();
        ResponseStatusException unauthenticated = assertThrows(ResponseStatusException.class,
                () -> PlatformSession.requireDepartment(anonymous, "教务处"));
        assertEquals(HttpStatus.UNAUTHORIZED, unauthenticated.getStatusCode());

        var student = TestStudents.register(api);
        ResponseStatusException wrongRole = assertThrows(ResponseStatusException.class,
                () -> PlatformSession.requireDepartment(student, "教务处"));
        assertEquals(HttpStatus.FORBIDDEN, wrongRole.getStatusCode());

        // 种子账号覆盖四部门，但权限仍按部门逐次校验：临时限定教务处的客服不能处理后勤单
        String limitedUsername = TempStaff.create(db, "test_scope_platform", "限定教务处客服", "AGENT", "教务处");
        try {
            MockHttpSession limited = staffLogin(limitedUsername);
            assertEquals(limitedUsername, PlatformSession.requireDepartment(limited, "教务处").username());
            ResponseStatusException denied = assertThrows(ResponseStatusException.class,
                    () -> PlatformSession.requireDepartment(limited, "后勤保障处"));
            assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        } finally {
            TempStaff.delete(db, limitedUsername);
        }
    }

    @Test void logoutInvalidatesStaffSession() throws Exception {
        MockHttpSession staff = staffLogin("staff01");
        api.perform(post("/api/v1/auth/logout").session(staff).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNoContent());
        api.perform(get("/api/v1/auth/me").session(staff)).andExpect(status().isUnauthorized());
    }

    @Test void adminCanQueryAuditEventsAndOthersCannot() throws Exception {
        MockHttpSession admin = staffLogin("admin01");
        api.perform(get("/api/v1/platform/audit-events?limit=20").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].action").isNotEmpty());

        api.perform(get("/api/v1/platform/audit-events").session(staffLogin("staff01")))
                .andExpect(status().isForbidden());
        api.perform(get("/api/v1/platform/audit-events").session(staffLogin("agent01")))
                .andExpect(status().isForbidden());
        api.perform(get("/api/v1/platform/audit-events")).andExpect(status().isUnauthorized());
    }

    @Test void studentLoginClearsPreviousStaffIdentityInSameSession() throws Exception {
        MockHttpSession session = staffLogin("staff01");
        String username = "s" + UUID.randomUUID().toString().substring(0, 8);
        api.perform(post("/api/v1/auth/register").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "student-pass-123"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("STUDENT"));
        api.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("STUDENT"))
                .andExpect(jsonPath("$.username").value(username));
        // 学生会话不能再用工作人员身份进知识运营台
        api.perform(get("/api/v1/admin/knowledge").session(session)).andExpect(status().isForbidden());
    }
}
