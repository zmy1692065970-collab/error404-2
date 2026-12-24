package com.campus.desk.knowledge;

import com.campus.desk.DemoGuideFixtures;
import com.campus.desk.TestStudents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 回答不截断、引用资料可打开查看全文。 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(DemoGuideFixtures.class)
class SourceDisplayTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private String[] insertPublished(String title, String body) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String itemId = "k-src-" + suffix;
        String versionId = "v-src-" + suffix;
        db.update("INSERT INTO knowledge_item(id, code, title, category, owner, published_version_id) VALUES (?,?,?,?,?,?)",
                itemId, "SRC-" + suffix, title, "教务", "测试", versionId);
        db.update("INSERT INTO knowledge_version(id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) "
                        + "VALUES (?,?,?,?,?,?,?,CURRENT_DATE,NULL)",
                versionId, itemId, "v1.0", "已发布", body, "全校师生", "测试来源");
        return new String[]{itemId, versionId};
    }

    @Test void studentCanOpenPublishedSourceByIdWhileOtherVisitorsAreRejected() throws Exception {
        String body = "办理地点：真诚图书馆一层服务台。\n所需材料：学生证。\n".repeat(30);
        String[] ids = insertPublished("长文档查看测试", body);
        MockHttpSession session = TestStudents.register(api);

        var response = api.perform(get("/api/v1/knowledge/published/" + ids[1]).session(session))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode doc = json.readTree(response.getContentAsByteArray());
        assertEquals("长文档查看测试", doc.path("title").asText());
        assertEquals(body, doc.path("body").asText());
        assertEquals("v1.0", doc.path("version").asText());
        assertEquals("全校师生", doc.path("scope").asText());

        api.perform(get("/api/v1/knowledge/published/" + ids[1])).andExpect(status().isUnauthorized());
    }

    @Test void legacyAnswerSourceCanBeLookedUpByTitleAndVersion() throws Exception {
        String body = "旧回答保存的来源标题带有“知识库 · ”前缀。";
        String[] ids = insertPublished("旧来源兼容测试", body);
        MockHttpSession session = TestStudents.register(api);
        var response = api.perform(get("/api/v1/knowledge/published/lookup")
                        .param("title", "知识库 · 旧来源兼容测试").param("version", "v1.0").session(session))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode doc = json.readTree(response.getContentAsByteArray());
        assertEquals(ids[1], doc.path("id").asText());
        assertEquals(body, doc.path("body").asText());
    }

    @Test void offlineSourceReturnsNotFound() throws Exception {
        String[] ids = insertPublished("已下架来源测试", "不应再被学生打开。");
        db.update("UPDATE knowledge_version SET status='已下架' WHERE id=?", ids[1]);
        MockHttpSession session = TestStudents.register(api);
        api.perform(get("/api/v1/knowledge/published/" + ids[1]).session(session)).andExpect(status().isNotFound());
    }

    @Test void longAnswerIsStoredAndReturnedWithoutTruncation() throws Exception {
        MockHttpSession session = TestStudents.register(api);
        String student = (String) session.getAttribute("student");
        String[] ids = insertPublished("长回答来源测试", "来源正文。");
        String longAnswer = "这是一段完整的回答，不应被截断：办理地点在一层大厅，开放时间为工作日 8:30-17:00，需要携带校园卡和学生证[1]。".repeat(20);
        assertTrue(longAnswer.length() > 1000);
        db.update("INSERT INTO student_question(student, question, answer, kind, answered_at, source_title, source_version, source_scope, source_id, conversation_id) "
                        + "VALUES (?,?,?,?,CURRENT_TIMESTAMP,?,?,?,?,NULL)",
                student, "长回答是否截断测试", longAnswer, "ANSWERED", "知识库 · 长回答来源测试", "v1.0", "全校师生", ids[1]);
        var response = api.perform(get("/api/v1/questions").session(session))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode history = json.readTree(response.getContentAsByteArray());
        JsonNode found = null;
        for (JsonNode item : history) {
            if ("长回答是否截断测试".equals(item.path("text").asText())) {
                found = item;
            }
        }
        assertNotNull(found);
        assertEquals(longAnswer, found.path("answer").asText());
        assertEquals(ids[1], found.at("/evidence/sourceId").asText());
    }
}
