package com.campus.desk.tickets;

import com.campus.desk.TempStaff;
import com.campus.desk.TestStudents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 人工客服回复单 → AI/模板初稿 → 客服修改 → 申请知识库 → 知识审核发布。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class TicketKnowledgeFlowTest {
    private static final String REVIEWER = "test_kb_reviewer";

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test void agentTicketAnswerBecomesReviewedKnowledgeItem() throws Exception {
        TempStaff.create(db, REVIEWER, "知识审核员", "STAFF", "");
        try {
            var student = TestStudents.register(api);
            var agent = login("agent01");
            var reviewer = login(REVIEWER);
            String id = createTicket(student, "宿舍空调坏了怎么报修？");
            api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(status().isOk());
            api.perform(post("/api/v1/tickets/{id}/notes", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("body", "内部备注-保密"))))
                .andExpect(status().isNoContent());

            // 还没有人工客服回复时不能生成初稿
            send(agent, "/api/v1/tickets/{id}/knowledge-draft", id, Map.of(), 409);

            reply(agent, id, "请在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象，提交后保留报修编号用于查询进度。");
            send(student, "/api/v1/tickets/{id}/knowledge-draft", id, Map.of(), 403);
            send(reviewer, "/api/v1/tickets/{id}/knowledge-draft", id, Map.of(), 403);

            JsonNode draft = send(agent, "/api/v1/tickets/{id}/knowledge-draft", id, Map.of(), 200);
            assertEquals("模板整理（模型未返回有效草稿）", draft.path("mode").asText());
            assertEquals("宿舍空调坏了怎么报修", draft.path("title").asText());
            assertEquals("后勤", draft.path("category").asText());
            assertTrue(draft.path("body").asText().contains("宿舍空调坏了怎么报修"));
            assertTrue(draft.path("body").asText().contains("后勤报修入口"));
            assertTrue(draft.path("sourceTitle").asText().contains("人工客服咨询单"));
            assertTrue(draft.path("sourceTitle").asText().contains("#"));
            assertFalse(draft.toString().contains("内部备注"));
            assertEquals(1, draft.path("agentReplies").size());

            // 客服可修改初稿后申请；学生与知识审核员不能通过客服入口申请
            Map<String, Object> proposal = Map.of(
                "title", "宿舍设施报修指引",
                "category", "后勤",
                "body", "宿舍设施损坏时，请在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象，提交后保留报修编号用于查询进度。",
                "applicability", "全校学生",
                "sourceTitle", draft.path("sourceTitle").asText(),
                "validTo", "2027-08-31");
            send(student, "/api/v1/tickets/{id}/knowledge-proposal", id, proposal, 403);
            send(reviewer, "/api/v1/tickets/{id}/knowledge-proposal", id, proposal, 403);
            send(agent, "/api/v1/tickets/{id}/knowledge-proposal", id,
                Map.of("title", "x", "category", "后勤", "body", "正文内容足够长"), 400);
            JsonNode pending = send(agent, "/api/v1/tickets/{id}/knowledge-proposal", id, proposal, 200);
            assertEquals("待审核", pending.path("status").asText());
            assertEquals("宿舍设施报修指引", pending.path("title").asText());
            assertEquals("人工客服专员", pending.path("owner").asText());
            assertEquals("人工客服专员", pending.path("submitter").asText());
            assertEquals("2027-08-31", pending.path("validTo").asText());
            String versionId = pending.path("versionId").asText();

            // 客服(AGENT)不能进入知识运营台自行审批通过
            api.perform(post("/api/v1/admin/knowledge/{id}/approve", versionId).session(agent))
                .andExpect(status().isForbidden());

            api.perform(post("/api/v1/admin/knowledge/{id}/approve", versionId).session(reviewer))
                .andExpect(status().isOk());
            String status = db.queryForObject("SELECT status FROM knowledge_version WHERE id=?", String.class, versionId);
            assertEquals("已发布", status);
            Integer audit = db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='KNOWLEDGE_PROPOSED' AND target_id=?",
                Integer.class, versionId);
            assertEquals(1, audit);
            Integer approved = db.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action='KNOWLEDGE_APPROVED' AND target_id=?",
                Integer.class, versionId);
            assertEquals(1, approved);
        } finally {
            TempStaff.delete(db, REVIEWER);
        }
    }

    @Test void rejectedProposalReturnsToDraftAndWithdrawnTicketIsBlocked() throws Exception {
        var student = TestStudents.register(api);
        var agent = login("agent01");
        var staff = login("staff01");

        String id = createTicket(student, "校园卡补办需要带什么？");
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(status().isOk());
        reply(agent, id, "请携带本人身份证件到校园卡服务中心办理补卡，原卡余额自动转入新卡。");
        JsonNode rejected = send(agent, "/api/v1/tickets/{id}/knowledge-proposal", id,
            Map.of("title", "校园卡补办材料说明", "category", "校园卡",
                "body", "补办校园卡请携带本人身份证件到校园卡服务中心办理，原卡余额自动转入新卡。",
                "applicability", "全校学生"), 200);
        String versionId = rejected.path("versionId").asText();
        api.perform(post("/api/v1/admin/knowledge/{id}/reject", versionId).session(staff)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("reason", "请补充办理时间"))))
            .andExpect(status().isOk());
        assertEquals("草稿", db.queryForObject("SELECT status FROM knowledge_version WHERE id=?", String.class, versionId));

        String withdrawnId = createTicket(student, "宿舍热水几点供应？");
        api.perform(post("/api/v1/tickets/{id}/accept", withdrawnId).session(agent)).andExpect(status().isOk());
        reply(agent, withdrawnId, "宿舍热水供应时间为每天 6:00-23:00。");
        api.perform(post("/api/v1/tickets/{id}/withdraw", withdrawnId).session(student)).andExpect(status().isOk());
        send(agent, "/api/v1/tickets/{id}/knowledge-draft", withdrawnId, Map.of(), 409);
        send(agent, "/api/v1/tickets/{id}/knowledge-proposal", withdrawnId, Map.of(
            "title", "宿舍热水供应时间", "category", "后勤", "body", "宿舍热水供应时间为每天 6:00-23:00。"), 409);
    }

    private String createTicket(MockHttpSession student, String text) throws Exception {
        var result = api.perform(post("/api/v1/tickets").session(student)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("text", text, "department", "后勤保障处", "consent", true))))
            .andReturn().getResponse();
        assertEquals(201, result.getStatus(), result.getContentAsString(StandardCharsets.UTF_8));
        return json.readTree(result.getContentAsString(StandardCharsets.UTF_8)).path("id").asText();
    }

    private void reply(MockHttpSession agent, String id, String text) throws Exception {
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("body", text))))
            .andExpect(status().isOk());
    }

    private JsonNode send(MockHttpSession session, String url, String id, Map<String, Object> body, int expected)
        throws Exception {
        MvcResult result = api.perform(post(url, id).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
            .andReturn();
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(expected, result.getResponse().getStatus(), content);
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = api.perform(post("/api/v1/auth/staff/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
            .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
