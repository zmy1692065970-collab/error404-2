package com.campus.desk.knowledge;

import com.campus.desk.TempStaff;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * K01~K07 审核发布流水线的端到端行为（RAG 关闭，验证状态机与持久化）。
 * 演示种子只保留 staff01（知识维护）；跨人审核用测试内临时创建的同事账号验证，不增加演示账号。
 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class KnowledgePipelineTest {
    private static final String BASE = "/api/v1/admin/knowledge";
    private static final String EDITOR = "staff01";
    private static final String REVIEWER = "test_reviewer";
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    private final Map<String, MockHttpSession> sessions = new HashMap<>();

    @BeforeEach
    void createTemporaryReviewer() {
        TempStaff.create(db, REVIEWER, "临时审核员", "STAFF", "");
    }

    @AfterEach
    void removeTemporaryReviewer() {
        TempStaff.delete(db, REVIEWER);
    }

    private MockHttpSession staffSession(String username) throws Exception {
        MockHttpSession cached = sessions.get(username);
        if (cached != null) {
            return cached;
        }
        var result = api.perform(post("/api/v1/auth/staff/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("STAFF"))
            .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        sessions.put(username, session);
        return session;
    }

    private Map<String, Object> draft(String title, LocalDate from, LocalDate to) {
        Map<String, Object> form = new HashMap<>();
        form.put("title", title);
        form.put("category", "其他");
        form.put("body", "校园快递点在东门驿站，凭取件码取件，超过七天未取会退回寄件人。");
        form.put("applicability", "各校区学生");
        form.put("sourceTitle", "校园事务服务台");
        form.put("validFrom", from.toString());
        form.put("validTo", to == null ? null : to.toString());
        return form;
    }

    private ResultActions call(String method, String path, String username, Object body) throws Exception {
        var request = switch (method) {
            case "POST" -> post(path);
            case "PUT" -> put(path);
            default -> get(path);
        };
        if (username != null) {
            request = request.session(staffSession(username));
        }
        if (body != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        return api.perform(request);
    }

    private JsonNode created(String title) throws Exception {
        var response = call("POST", BASE, EDITOR, draft(title, LocalDate.now(), null))
            .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    @Test void fullPipelinePublishesAndOfflines() throws Exception {
        var item = created("快递点取件指引");
        assertEquals("草稿", item.path("status").asText());
        String id = item.path("versionId").asText();
        assertTrue(item.path("code").asText().startsWith("K-"));
        // 新建人显示为当前登录工作人员
        assertEquals("知识维护专员", item.path("owner").asText());

        call("POST", BASE + "/" + id + "/submit", EDITOR, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("待审核"));

        // 自审拦截：提交人/编写人本人审批自己的条目应被拒绝，需要另一位同事（BR-06）
        call("POST", BASE + "/" + id + "/approve", EDITOR, null)
            .andExpect(status().isForbidden());

        call("POST", BASE + "/" + id + "/approve", REVIEWER, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已发布"));
        assertEquals(id, db.queryForObject("SELECT published_version_id FROM knowledge_item WHERE id=?",
            String.class, item.path("itemId").asText()));

        // 自己的操作在全局审计表可追查（成员 A 的 audit_event）
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='KNOWLEDGE_APPROVED' AND target_id=? AND actor_name='临时审核员'",
                Integer.class, id));

        call("POST", BASE + "/" + id + "/offline", REVIEWER, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已下架"));
        assertNull(db.queryForObject("SELECT published_version_id FROM knowledge_item WHERE id=?",
            String.class, item.path("itemId").asText()));
    }

    @Test void rejectReturnsDraftAndKeepsReason() throws Exception {
        var item = created("宿舍报修补充说明");
        String id = item.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", EDITOR, null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/reject", REVIEWER, Map.of("reason", "缺少报修入口链接"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("草稿"));
        var reviews = call("GET", BASE + "/reviews", REVIEWER, null)
            .andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(reviews.contains("缺少报修入口链接"));
    }

    @Test void stateGuardsRejectIllegalTransitions() throws Exception {
        var item = created("状态机守门");
        String id = item.path("versionId").asText();
        // 草稿不能直接审批
        call("POST", BASE + "/" + id + "/approve", REVIEWER, null).andExpect(status().isConflict());
        // 草稿不能下架
        call("POST", BASE + "/" + id + "/offline", REVIEWER, null).andExpect(status().isConflict());
        // 未登录
        call("GET", BASE, null, null).andExpect(status().isUnauthorized());
        // 自己编写的条目不能自己审批
        call("POST", BASE + "/" + id + "/submit", EDITOR, null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", EDITOR, null).andExpect(status().isForbidden());
        assertEquals(1, db.queryForObject(
            "SELECT COUNT(*) FROM audit_event WHERE action='KNOWLEDGE_REVIEW' AND result='DENIED' AND target_id=?",
            Integer.class, id));
    }

    @Test void expiredValidityCannotPublish() throws Exception {
        var item = call("POST", BASE, EDITOR,
            draft("过期资料", LocalDate.now().minusDays(10), LocalDate.now().minusDays(1)))
            .andExpect(status().isCreated()).andReturn().getResponse();
        JsonNode node = json.readTree(item.getContentAsByteArray());
        String id = node.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", EDITOR, null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", REVIEWER, null)
            .andExpect(status().isUnprocessableEntity());
    }

    @Test void expireRunOfflinesOverduePublishedVersions() throws Exception {
        var item = created("到期自动下架");
        String id = item.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", EDITOR, null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", REVIEWER, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已发布"));
        // 模拟时间流逝：把有效期推到昨天
        db.update("UPDATE knowledge_version SET valid_to=? WHERE id=?", LocalDate.now().minusDays(1), id);
        call("POST", BASE + "/expire", REVIEWER, null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.expired").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        assertEquals("已下架", db.queryForObject("SELECT status FROM knowledge_version WHERE id=?", String.class, id));
    }
}
