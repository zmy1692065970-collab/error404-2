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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class TicketFlowTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test void fullReplyLifecycle() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        String id = createTicket(student, "图书馆座位预约系统故障反馈");

        // 学生本人可看到详情与空消息列表
        api.perform(get("/api/v1/tickets/{id}", id).session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("待受理"))
                .andExpect(jsonPath("$.messages").isEmpty());

        // 客服受理 → 处理中
        MockHttpSession agent = staffLogin("agent01");
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("处理中"));
        api.perform(get("/api/v1/tickets/{id}", id).session(student))
                .andExpect(jsonPath("$.ticket.status").value("处理中"));

        // 客服回复 → 已回复
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                        .contentType(MediaType.APPLICATION_JSON).content(body("已帮你登记，请提供学号后四位")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("已回复"));
        var detail = detail(student, id);
        assertEquals("已回复", detail.at("/ticket/status").asText());
        assertEquals(1, detail.at("/messages").size());
        assertEquals("AGENT", detail.at("/messages/0/authorKind").asText());
        assertEquals("已帮你登记，请提供学号后四位", detail.at("/messages/0/body").asText());

        // 学生追问 → 处理中
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(student)
                        .contentType(MediaType.APPLICATION_JSON).content(body("学号后四位是 1024")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("处理中"))
                .andExpect(jsonPath("$.messages[1].authorKind").value("STUDENT"))
                .andExpect(jsonPath("$.messages[1].body").value("学号后四位是 1024"));
        // 学生追问后客服再次回复 → 已回复
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                        .contentType(MediaType.APPLICATION_JSON).content(body("已处理完成，请重新登录尝试")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("已回复"))
                .andExpect(jsonPath("$.ticket.messageCount").value(3));

        // 学生确认已解决 → 已关闭
        api.perform(post("/api/v1/tickets/{id}/close", id).session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("已关闭"));
        // 已关闭不可再发消息
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(student)
                        .contentType(MediaType.APPLICATION_JSON).content(body("关闭后还能追问吗")))
                .andExpect(status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                        .contentType(MediaType.APPLICATION_JSON).content(body("关闭后客服还能回复吗")))
                .andExpect(status().isConflict());

        // 学生重新开启 → 待受理
        api.perform(post("/api/v1/tickets/{id}/reopen", id).session(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("待受理"));
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(student)
                        .contentType(MediaType.APPLICATION_JSON).content(body("问题又出现了")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("待受理"))
                .andExpect(jsonPath("$.ticket.messageCount").value(4));

        // 审计成功事件覆盖全流程
        var actions = db.queryForList("SELECT action FROM audit_event WHERE target_type='TICKET' AND target_id=? ORDER BY id",
                String.class, id);
        assertTrue(actions.containsAll(java.util.List.of("TICKET_CREATED", "TICKET_ACCEPTED", "TICKET_REPLIED",
                "TICKET_MESSAGE_SENT", "TICKET_CLOSED", "TICKET_REOPENED")), "audit actions=" + actions);
    }

    @Test void permissionsAndValidation() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        MockHttpSession otherStudent = TestStudents.register(api);
        String id = createTicket(student, "宿舍热水供应时间咨询");

        // 未登录 401
        api.perform(get("/api/v1/tickets/{id}", id)).andExpect(status().isUnauthorized());
        api.perform(post("/api/v1/tickets/{id}/messages", id).contentType(MediaType.APPLICATION_JSON)
                .content(body("匿名消息"))).andExpect(status().isUnauthorized());

        // 他人访问按不存在处理
        api.perform(get("/api/v1/tickets/{id}", id).session(otherStudent)).andExpect(status().isNotFound());
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(otherStudent)
                .contentType(MediaType.APPLICATION_JSON).content(body("我不是本人"))).andExpect(status().isNotFound());
        api.perform(post("/api/v1/tickets/{id}/close", id).session(otherStudent)).andExpect(status().isNotFound());
        api.perform(post("/api/v1/tickets/{id}/reopen", id).session(otherStudent)).andExpect(status().isNotFound());
        api.perform(post("/api/v1/tickets/{id}/withdraw", id).session(otherStudent)).andExpect(status().isNotFound());

        // 学生不能受理；客服不能关闭/重开
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(student)).andExpect(status().isForbidden());
        MockHttpSession agent = staffLogin("agent01");
        api.perform(post("/api/v1/tickets/{id}/close", id).session(agent)).andExpect(status().isForbidden());
        api.perform(post("/api/v1/tickets/{id}/reopen", id).session(agent)).andExpect(status().isForbidden());

        // 种子客服 agent01 已授权全部部门，可处理学生事务中心咨询单；另用临时限定部门的客服验证越权仍被拒绝
        String limitedAgent = TempStaff.create(db, "test_ticket_limited", "限定教务处客服", "AGENT", "教务处");
        try {
            api.perform(get("/api/v1/tickets/{id}", id).session(staffLogin(limitedAgent))).andExpect(status().isForbidden());
            api.perform(post("/api/v1/tickets/{id}/accept", id).session(staffLogin(limitedAgent))).andExpect(status().isForbidden());
            api.perform(post("/api/v1/tickets/{id}/messages", id).session(staffLogin(limitedAgent))
                    .contentType(MediaType.APPLICATION_JSON).content(body("越权回复"))).andExpect(status().isForbidden());
        } finally {
            TempStaff.delete(db, limitedAgent);
        }
        // 普通知识维护工作人员和非客服角色 403
        api.perform(get("/api/v1/tickets/{id}", id).session(staffLogin("staff01"))).andExpect(status().isForbidden());
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(staffLogin("staff01"))
                .contentType(MediaType.APPLICATION_JSON).content(body("非客服回复"))).andExpect(status().isForbidden());

        // 空消息 / 超长消息 400
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("   "))).andExpect(status().isBadRequest());
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("长".repeat(1001)))).andExpect(status().isBadRequest());

        // 未受理不能越过受理直接回复；受理后工作台列表带更新时间与最后一条消息摘要
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("尚未受理就回复"))).andExpect(status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticket.status").value("处理中"));
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("已安排师傅上门检查"))).andExpect(status().isOk());
        String staffList = api.perform(get("/api/v1/tickets/staff").session(agent))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode list = json.readTree(staffList);
        JsonNode mine = null;
        for (JsonNode item : list) if (item.path("id").asText().equals(id)) mine = item;
        assertNotNull(mine);
        assertEquals("已回复", mine.path("status").asText());
        assertEquals("已安排师傅上门检查", mine.path("lastMessage").asText());
        assertEquals(1, mine.path("messageCount").asInt());
        assertFalse(mine.path("updatedAt").asText().isEmpty());
    }

    private String createTicket(MockHttpSession student, String text) throws Exception {
        MvcResult result = api.perform(post("/api/v1/tickets").session(student)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("text", text, "department", "学生事务中心", "consent", true))))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("id").asText();
    }

    private JsonNode detail(MockHttpSession session, String id) throws Exception {
        String text = api.perform(get("/api/v1/tickets/{id}", id).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(text);
    }

    private static String body(String text) throws Exception {
        return new ObjectMapper().writeValueAsString(Map.of("body", text));
    }

    private MockHttpSession staffLogin(String username) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
