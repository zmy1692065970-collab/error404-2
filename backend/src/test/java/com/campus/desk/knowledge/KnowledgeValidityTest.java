package com.campus.desk.knowledge;

import com.campus.desk.TempStaff;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 知识运营台：分页检索与有效期调整（C 模块新增能力）。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class KnowledgeValidityTest {
    private static final String BASE = "/api/v1/admin/knowledge";
    private static final String REVIEWER = "test_validity_reviewer";
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    private MockHttpSession editor;
    private MockHttpSession reviewer;

    @BeforeEach
    void setUp() throws Exception {
        TempStaff.create(db, REVIEWER, "临时有效期审核员", "STAFF", "");
        editor = login("staff01");
        reviewer = login(REVIEWER);
    }

    @AfterEach
    void tearDown() {
        TempStaff.delete(db, REVIEWER);
    }

    private MockHttpSession login(String username) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
            .andExpect(status().isOk())
            .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String createPublished(String title) throws Exception {
        Map<String, Object> form = new HashMap<>();
        form.put("title", title);
        form.put("category", "其他");
        form.put("body", "这是一条用于验证有效期调整与分页检索的知识条目正文内容。");
        form.put("applicability", "各校区学生");
        form.put("sourceTitle", "有效期测试来源");
        form.put("validFrom", LocalDate.now().minusDays(1).toString());
        form.put("validTo", LocalDate.now().plusDays(30).toString());
        JsonNode created = body(api.perform(post(BASE).session(editor)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String versionId = created.get("versionId").asText();
        api.perform(post(BASE + "/" + versionId + "/submit").session(editor)).andExpect(status().isOk());
        api.perform(post(BASE + "/" + versionId + "/approve").session(reviewer)).andExpect(status().isOk());
        return versionId;
    }

    private JsonNode body(String content) throws Exception {
        return json.readTree(content);
    }

    @Test
    void pageFiltersByKeywordAndSupportsValidityChange() throws Exception {
        String title = "有效期调整验证条目-" + UUID.randomUUID().toString().substring(0, 8);
        String versionId = createPublished(title);

        // 分页搜索：命中的条目包含刚发布的版本
        var result = api.perform(get(BASE + "/page").param("q", title).param("page", "0").param("size", "10")
                .session(editor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].versionId").value(versionId))
            .andReturn();
        JsonNode page = json.readTree(result.getResponse().getContentAsString());
        assertTrue(page.path("items").get(0).path("validTo").asText().startsWith(LocalDate.now().plusDays(30).toString()));

        // 已发布条目直接调整有效期：保持已发布并同步元数据
        String to = LocalDate.now().plusDays(90).toString();
        api.perform(put(BASE + "/" + versionId + "/validity").session(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("validFrom", LocalDate.now().minusDays(5).toString(), "validTo", to))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("已发布"))
            .andExpect(jsonPath("$.validTo").value(to))
            .andExpect(jsonPath("$.sourceTitle").value("有效期测试来源"));
    }

    @Test
    void pastValidToTakesPublishedVersionOffline() throws Exception {
        String title = "过期即下架验证条目-" + UUID.randomUUID().toString().substring(0, 8);
        String versionId = createPublished(title);
        api.perform(put(BASE + "/" + versionId + "/validity").session(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("validFrom", LocalDate.now().minusDays(30).toString(),
                    "validTo", LocalDate.now().minusDays(1).toString()))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("已下架"));
        String published = db.queryForObject(
            "SELECT published_version_id FROM knowledge_item WHERE id = (SELECT item_id FROM knowledge_version WHERE id=?)",
            String.class, versionId);
        assertEquals(null, published);
    }

    @Test
    void pendingVersionCannotChangeValidityAndRangeIsValidated() throws Exception {
        Map<String, Object> form = new HashMap<>();
        String title = "待审核有效期校验条目-" + UUID.randomUUID().toString().substring(0, 8);
        form.put("title", title);
        form.put("category", "其他");
        form.put("body", "这是一条用于验证待审核状态不能调整有效期的知识条目正文内容。");
        form.put("applicability", "各校区学生");
        form.put("sourceTitle", "有效期测试来源");
        form.put("validFrom", LocalDate.now().toString());
        form.put("validTo", null);
        JsonNode created = body(api.perform(post(BASE).session(editor)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String versionId = created.get("versionId").asText();
        api.perform(post(BASE + "/" + versionId + "/submit").session(editor)).andExpect(status().isOk());

        api.perform(put(BASE + "/" + versionId + "/validity").session(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("validFrom", LocalDate.now().toString()))))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("待审核的版本请先撤回再调整有效期"));

        api.perform(post(BASE + "/" + versionId + "/withdraw").session(editor)).andExpect(status().isOk());
        api.perform(put(BASE + "/" + versionId + "/validity").session(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("validFrom", LocalDate.now().toString(),
                    "validTo", LocalDate.now().minusDays(1).toString()))))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.message").value("有效期结束不能早于开始"));

        api.perform(put(BASE + "/" + versionId + "/validity").session(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("validTo", LocalDate.now().plusDays(1).toString()))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("缺少生效日期"));
    }
}
