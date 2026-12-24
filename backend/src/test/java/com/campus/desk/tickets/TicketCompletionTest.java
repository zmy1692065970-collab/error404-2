package com.campus.desk.tickets;

import com.campus.desk.TestStudents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/** D 模块的提交幂等、撤销终态和并发状态转换回归。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class TicketCompletionTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private void change(MockHttpSession user, String id, String action, Map<String, ?> data, int expected) throws Exception {
        var response = api.perform(post("/api/v1/tickets/{id}/{action}", id, action).session(user)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data))).andReturn().getResponse();
        assertEquals(expected, response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test void assistantUsesPublishedKnowledgeAndNeverSendsOrLeaksNotes() throws Exception {
        // 生产初始化不再内置教学示例知识，测试自行准备一条已发布资料。
        db.update("MERGE INTO knowledge_item (id, code, title, category, owner, published_version_id) KEY (id) VALUES (?,?,?,?,?,?)",
                "k-test-card", "K-TEST-CARD", "校园卡挂失与补卡", "校园卡", "校园卡服务中心", "v-test-card-1");
        db.update("MERGE INTO knowledge_version (id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) KEY (id) VALUES (?,?,?,?,?,?,?,DATE '2025-01-01', DATE '2030-12-31')",
                "v-test-card-1", "k-test-card", "v1.0", "已发布",
                "先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。",
                "在校学生", "教学示例指南");
        var student = TestStudents.register(api);
        var agent = login("agent01");
        var id = idOf(submit(student, Map.of("text", "校园卡丢了怎么挂失", "department", "校园卡服务中心", "consent", true), 201));
        change(agent, id, "notes", Map.of("body", "绝不能进入摘要的内部备注"), 204);
        change(student, id, "assist", Map.of(), 403);
        change(agent, id, "assist", Map.of("draft", "长".repeat(1001)), 400);
        var result = api.perform(post("/api/v1/tickets/{id}/assist", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse();
        assertEquals(200, result.getStatus());
        var output = json.readTree(result.getContentAsString(StandardCharsets.UTF_8));
        assertFalse(output.toString().contains("内部备注"));
        assertEquals("资料摘录", output.path("mode").asText());
        assertTrue(output.path("reply").asText().contains("挂失"));
        assertEquals(0, detail(student, id).path("messages").size());
        accept(agent,id);
        assertTrue(detail(agent,id).at("/ticket/firstReplyAt").isNull());
        reply(agent,id,"已核实");
        assertTrue(detail(agent,id).at("/ticket/firstReplyAt").isTextual());
    }

    @Test void routingNotesAndRatingsRespectVisibilityAndState() throws Exception {
        var student = TestStudents.register(api);
        var another = TestStudents.register(api);
        var agent = login("agent01");
        Map<String,Object> input = Map.of("text", "报修进度", "department", "教务处", "consent", true,
                "requestId", UUID.randomUUID().toString());
        String id = idOf(submit(student, input, 201));
        change(student, id, "notes", Map.of("body", "测试"), 403);
        change(agent, id, "notes", Map.of("body", "私有交接记录"), 204);
        assertFalse(detail(student, id).toString().contains("私有交接记录"));
        assertTrue(detail(agent, id).toString().contains("私有交接记录"));
        change(agent, id, "priority", Map.of("priority", "未知"), 400);
        change(agent, id, "priority", Map.of("priority", "紧急"), 204);
        accept(agent, id);
        change(agent, id, "transfer", Map.of("department", "教务处", "reason", "重复"), 400);
        change(agent, id, "transfer", Map.of("department", "后勤保障处", "reason", "设施报修"), 409);
        change(another, id, "transfer-consent", Map.of("allowed", true), 404);
        change(student, id, "transfer-consent", Map.of("allowed", true), 204);
        change(agent, id, "transfer", Map.of("department", "后勤保障处", "reason", "设施报修"), 204);
        change(agent, id, "transfer", Map.of("department", "教务处", "reason", "再次转交"), 409);
        assertEquals(id, idOf(submit(student, input, 201)));
        var moved = detail(agent, id);
        assertStatus(moved, "待受理");
        assertEquals("紧急", moved.at("/ticket/priority").asText());
        assertEquals("后勤保障处", moved.at("/ticket/department").asText());
        assertFalse(moved.toString().contains("私有交接记录"));
        assertTrue(detail(student, id).at("/messages/0/body").asText().contains("设施报修"));
        change(student, id, "rating", Map.of("stars", 5), 409);
        accept(agent, id);
        reply(agent, id, "已维修");
        change(student, id, "close", Map.of(), 200);
        change(agent, id, "notes", Map.of("body", "已关闭"), 409);
        change(another, id, "rating", Map.of("stars", 5), 404);
        change(student, id, "rating", Map.of("stars", 6), 400);
        change(student, id, "rating", Map.of("stars", 5), 204);
        change(student, id, "rating", Map.of("stars", 3), 409);
        assertEquals(5, detail(agent, id).at("/ticket/rating").asInt());
        change(student, id, "reopen", Map.of(), 200);
        assertTrue(detail(student, id).at("/ticket/rating").isNull());
    }

    @Test void requestIdMakesCreationIdempotentAndScopedToStudent() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        MockHttpSession otherStudent = TestStudents.register(api);
        MockHttpSession agent = login("agent01");
        String key = UUID.randomUUID().toString();
        Map<String, Object> payload = Map.of("text", "校园卡补办进度咨询", "department", "校园卡服务中心",
                "consent", true, "requestId", "  " + key + "  ");

        MvcResult first = submit(student, payload, 201);
        String id = json.readTree(first.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("id").asText();
        MvcResult replay = submit(student, payload, 201);
        assertEquals(id, idOf(replay), "同一学生同一请求标识必须返回原咨询单");
        assertEquals(1, count("SELECT COUNT(*) FROM student_ticket WHERE request_id=?", key));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_CREATED'", id));
        assertEquals(0, count("SELECT COUNT(*) FROM ticket_message WHERE ticket_id=?", id));

        submit(student, Map.of("text", "换了内容", "department", "校园卡服务中心", "consent", true,
                "requestId", key), 409);
        submit(student, Map.of("text", "校园卡补办进度咨询", "department", "教务处", "consent", true,
                "requestId", key), 409);
        MvcResult other = submit(otherStudent, payload, 201);
        assertNotEquals(id, idOf(other), "幂等键属于学生本人，不应跨账号泄露或复用咨询单");
        assertEquals(2, count("SELECT COUNT(*) FROM student_ticket WHERE request_id=?", key));

        // 旧客户端不传 requestId 仍可建单；每次都作为新的独立提交。
        Map<String, Object> legacy = Map.of("text", "旧版客户端咨询", "department", "教务处", "consent", true);
        assertNotEquals(idOf(submit(student, legacy, 201)), idOf(submit(student, legacy, 201)));
        submit(student, Map.of("text", "请求标识过长", "department", "教务处", "consent", true,
                "requestId", "k".repeat(65)), 400);

        // 客服可受理回放的同一张单，证明没有生成影子咨询单。
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    @Test void concurrentSubmissionWithSameRequestIdCreatesExactlyOneTicket() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        String key = UUID.randomUUID().toString();
        Map<String, Object> payload = Map.of("text", "并发重复点击只创建一单", "department", "后勤保障处",
                "consent", true, "requestId", key);
        int callers = 4;
        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    MvcResult result = api.perform(post("/api/v1/tickets").session(student)
                                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload)))
                            .andReturn();
                    assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
                    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                            .path("id").asText();
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            String firstId = futures.get(0).get(20, TimeUnit.SECONDS);
            for (Future<String> future : futures) assertEquals(firstId, future.get(20, TimeUnit.SECONDS));
            assertEquals(1, count("SELECT COUNT(*) FROM student_ticket WHERE request_id=?", key));
            assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_CREATED'", firstId));
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test void withdrawIsAvailableUntilTerminalAndThenEndsAllWrites() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        MockHttpSession otherStudent = TestStudents.register(api);
        MockHttpSession agent = login("agent01");
        MockHttpSession staff = login("staff01");
        String id = create(student, "想撤销的咨询");

        api.perform(post("/api/v1/tickets/{id}/withdraw", id).session(otherStudent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        api.perform(post("/api/v1/tickets/{id}/withdraw", id).session(staff)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        api.perform(post("/api/v1/tickets/{id}/withdraw", id).session(agent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        api.perform(post("/api/v1/tickets/{id}/close", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/reopen", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());

        assertStatus(withdraw(student, id), "已撤销");
        assertStatus(withdraw(student, id), "已撤销");
        assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_WITHDRAWN'", id));
        assertStatus(detail(student, id), "已撤销");
        postEmpty(student, id, "messages", "撤销后学生补充").andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("撤销后客服回复"))).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        api.perform(post("/api/v1/tickets/{id}/reopen", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertEquals(0, count("SELECT COUNT(*) FROM ticket_message WHERE ticket_id=?", id));
        // 撤销后可重新提交新单，旧单仍保持终态。
        String fresh = create(student, "撤销后重新提交");
        assertNotEquals(id, fresh);
        assertStatus(detail(student, id), "已撤销");

        // 受理后已回复仍可撤销，已有消息与审计保留，但撤销后不能继续回复。
        accept(agent, fresh);
        reply(agent, fresh, "客服已答复，可以处理");
        assertStatus(withdraw(student, fresh), "已撤销");
        JsonNode detail = detail(student, fresh);
        assertEquals(1, detail.path("messages").size());
        assertEquals("客服已答复，可以处理", detail.path("messages").get(0).path("body").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_WITHDRAWN'", fresh));
        postEmpty(agent, fresh, "messages", "已撤销后不能补发").andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());

        // 已关闭也是终态，不能通过撤销改写；但仍允许学生显式重新开启。
        String closed = create(student, "已确认解决后不可撤销");
        accept(agent, closed);
        reply(agent, closed, "问题已修复");
        api.perform(post("/api/v1/tickets/{id}/close", closed).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        api.perform(post("/api/v1/tickets/{id}/withdraw", closed).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertStatus(detail(student, closed), "已关闭");
        api.perform(post("/api/v1/tickets/{id}/reopen", closed).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertStatus(detail(student, closed), "待受理");
    }

    @Test void lateRepliesAndCloseAreRejectedWhileOnlyRepliedCanBeConfirmed() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        MockHttpSession agent = login("agent01");
        String id = create(student, "核对状态门禁");
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(body("未受理时不能回复"))).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertEquals(0, count("SELECT COUNT(*) FROM ticket_message WHERE ticket_id=?", id));
        accept(agent, id);
        api.perform(post("/api/v1/tickets/{id}/close", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertStatus(detail(student, id), "处理中");
        reply(agent, id, "请确认是否恢复");
        api.perform(post("/api/v1/tickets/{id}/close", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        api.perform(post("/api/v1/tickets/{id}/close", id).session(student)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_CLOSED'", id));
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_ACCEPTED'", id));
    }

    @Test void closeAndStudentFollowUpRaceLeavesExactlyOneConsistentOutcome() throws Exception {
        MockHttpSession student = TestStudents.register(api);
        MockHttpSession agent = login("agent01");
        String id = create(student, "并发关闭与追问");
        accept(agent, id);
        reply(agent, id, "已经处理完成");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> close = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return api.perform(post("/api/v1/tickets/{id}/close", id).session(student)).andReturn().getResponse().getStatus();
            });
            Future<Integer> followUp = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return api.perform(post("/api/v1/tickets/{id}/messages", id).session(student)
                        .contentType(MediaType.APPLICATION_JSON).content(body("我还想补充一个问题"))).andReturn().getResponse().getStatus();
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            List<Integer> statuses = List.of(close.get(20, TimeUnit.SECONDS), followUp.get(20, TimeUnit.SECONDS));
            assertTrue(statuses.containsAll(List.of(200, 409)), "同时只能有一个转换成功，实际 " + statuses);
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
        String finalStatus = db.queryForObject("SELECT status FROM student_ticket WHERE id=?", String.class, id);
        int messages = count("SELECT COUNT(*) FROM ticket_message WHERE ticket_id=?", id);
        int closes = count("SELECT COUNT(*) FROM audit_event WHERE target_id=? AND action='TICKET_CLOSED'", id);
        if ("已关闭".equals(finalStatus)) {
            assertEquals(1, messages, "关闭成功时追问必须回滚，不能留下关闭后的消息");
            assertEquals(1, closes);
        } else {
            assertEquals("处理中", finalStatus);
            assertEquals(2, messages, "追问成功时状态回到处理中，客服需再次答复");
            assertEquals(0, closes);
        }
    }

    private String create(MockHttpSession student, String text) throws Exception {
        return idOf(submit(student, Map.of("text", text, "department", "学生事务中心", "consent", true,
                "requestId", UUID.randomUUID().toString()), 201));
    }

    private MvcResult submit(MockHttpSession student, Map<String, Object> payload, int status) throws Exception {
        var action = api.perform(post("/api/v1/tickets").session(student)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload)));
        assertEquals(status, action.andReturn().getResponse().getStatus(),
                action.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        return action.andReturn();
    }

    private static String idOf(MvcResult result) throws Exception {
        return new ObjectMapper().readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions postEmpty(MockHttpSession session, String id,
                                                                          String action, String text) throws Exception {
        return api.perform(post("/api/v1/tickets/{id}/{action}", id, action).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("body", text))));
    }

    private void accept(MockHttpSession agent, String id) throws Exception {
        api.perform(post("/api/v1/tickets/{id}/accept", id).session(agent)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private void reply(MockHttpSession agent, String id, String text) throws Exception {
        api.perform(post("/api/v1/tickets/{id}/messages", id).session(agent)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("body", text)))).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private JsonNode detail(MockHttpSession session, String id) throws Exception {
        MvcResult result = api.perform(get("/api/v1/tickets/{id}", id).session(session)).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode withdraw(MockHttpSession student, String id) throws Exception {
        MvcResult result = api.perform(post("/api/v1/tickets/{id}/withdraw", id).session(student)).andReturn();
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static void assertStatus(JsonNode result, String expected) {
        assertEquals(expected, result.path("ticket").path("status").asText());
    }

    private String body(String text) throws Exception {
        return json.writeValueAsString(Map.of("body", text));
    }

    private int count(String sql, Object... args) {
        Integer value = db.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = api.perform(post("/api/v1/auth/staff/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
