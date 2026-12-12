package com.campus.desk.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** K01~K07 审核发布流水线的端到端行为（RAG 关闭，验证状态机与持久化）。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class KnowledgePipelineTest {
    private static final String BASE = "/api/v1/admin/knowledge";
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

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

    private ResultActions call(String method, String path, String user, String role, Object body) throws Exception {
        var request = switch (method) {
            case "POST" -> post(path);
            case "PUT" -> put(path);
            default -> get(path);
        };
        if (user != null) {
            request = request.header("X-Admin-User", user).header("X-Admin-Role", role);
        }
        if (body != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        return api.perform(request);
    }

    private JsonNode created(String title) throws Exception {
        var response = call("POST", BASE, "李编辑", "EDITOR", draft(title, LocalDate.now(), null))
            .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    @Test void fullPipelinePublishesAndOfflines() throws Exception {
        var item = created("快递点取件指引");
        assertEquals("草稿", item.path("status").asText());
        String id = item.path("versionId").asText();
        assertTrue(item.path("code").asText().startsWith("K-"));

        call("POST", BASE + "/" + id + "/submit", "李编辑", "EDITOR", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("待审核"));

        // 编辑与批准分离：同一个操作人即使有审核员角色也不能批准自己的条目（BR-06）
        call("POST", BASE + "/" + id + "/approve", "李编辑", "REVIEWER", null)
            .andExpect(status().isForbidden());

        call("POST", BASE + "/" + id + "/approve", "王审核", "REVIEWER", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已发布"));
        assertEquals(id, db.queryForObject("SELECT published_version_id FROM knowledge_item WHERE id=?",
            String.class, item.path("itemId").asText()));

        call("POST", BASE + "/" + id + "/offline", "王审核", "REVIEWER", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已下架"));
        assertNull(db.queryForObject("SELECT published_version_id FROM knowledge_item WHERE id=?",
            String.class, item.path("itemId").asText()));
    }

    @Test void rejectReturnsDraftAndKeepsReason() throws Exception {
        var item = created("宿舍报修补充说明");
        String id = item.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", "李编辑", "EDITOR", null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/reject", "王审核", "REVIEWER", Map.of("reason", "缺少报修入口链接"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("草稿"));
        var reviews = call("GET", BASE + "/reviews", "王审核", "REVIEWER", null)
            .andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(reviews.contains("缺少报修入口链接"));
    }

    @Test void stateGuardsRejectIllegalTransitions() throws Exception {
        var item = created("状态机守门");
        String id = item.path("versionId").asText();
        // 草稿不能直接审批
        call("POST", BASE + "/" + id + "/approve", "王审核", "REVIEWER", null).andExpect(status().isConflict());
        // 草稿不能下架
        call("POST", BASE + "/" + id + "/offline", "王审核", "REVIEWER", null).andExpect(status().isConflict());
        // 缺身份头
        call("GET", BASE, null, null, null).andExpect(status().isUnauthorized());
        // 编辑员不能审批
        call("POST", BASE + "/" + id + "/submit", "李编辑", "EDITOR", null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", "李编辑", "EDITOR", null).andExpect(status().isForbidden());
    }

    @Test void expiredValidityCannotPublish() throws Exception {
        var item = call("POST", BASE, "李编辑", "EDITOR",
            draft("过期资料", LocalDate.now().minusDays(10), LocalDate.now().minusDays(1)))
            .andExpect(status().isCreated()).andReturn().getResponse();
        JsonNode node = json.readTree(item.getContentAsByteArray());
        String id = node.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", "李编辑", "EDITOR", null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", "王审核", "REVIEWER", null)
            .andExpect(status().isUnprocessableEntity());
    }

    @Test void expireRunOfflinesOverduePublishedVersions() throws Exception {
        var item = created("到期自动下架");
        String id = item.path("versionId").asText();
        call("POST", BASE + "/" + id + "/submit", "李编辑", "EDITOR", null).andExpect(status().isOk());
        call("POST", BASE + "/" + id + "/approve", "王审核", "REVIEWER", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("已发布"));
        // 模拟时间流逝：把有效期推到昨天
        db.update("UPDATE knowledge_version SET valid_to=? WHERE id=?", LocalDate.now().minusDays(1), id);
        call("POST", BASE + "/expire", "王审核", "REVIEWER", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.expired").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        assertEquals("已下架", db.queryForObject("SELECT status FROM knowledge_version WHERE id=?", String.class, id));
    }
}
