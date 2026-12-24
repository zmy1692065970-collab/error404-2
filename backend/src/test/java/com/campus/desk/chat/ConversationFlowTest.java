package com.campus.desk.chat;

import com.campus.desk.DemoGuideFixtures;
import com.campus.desk.TestStudents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(DemoGuideFixtures.class)
class ConversationFlowTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private MockHttpSession student() throws Exception {
        return TestStudents.register(api);
    }

    private JsonNode ask(MockHttpSession session, Map<String, ?> data) throws Exception {
        var response = api.perform(post("/api/v1/questions").session(session).contentType("application/json")
                .content(json.writeValueAsBytes(data))).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode history(MockHttpSession session) throws Exception {
        var response = api.perform(get("/api/v1/questions").session(session)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    @Test void followUpStaysInOriginalCardAndExtendsExpiry() throws Exception {
        var session = student();
        var root = ask(session, Map.of("text", "校园卡去哪里补办？"));
        assertEquals("CLARIFY", root.path("kind").asText());
        assertEquals("ACTIVE", root.path("conversationStatus").asText());
        long rootId = root.path("id").asLong();
        assertEquals(rootId, root.path("conversationId").asLong());
        assertTrue(root.path("turns").isArray() && root.path("turns").isEmpty());
        Instant firstExpiry = Instant.parse(root.path("conversationExpiresAt").asText());

        var follow = ask(session, Map.of("text", "东校区", "replyTo", rootId));
        assertEquals("ANSWERED", follow.path("kind").asText());
        assertEquals("东校区", follow.at("/evidence/scope").asText());
        assertEquals(rootId, follow.path("conversationId").asLong());
        assertEquals(rootId, follow.path("replyTo").asLong());
        assertEquals("ACTIVE", follow.path("conversationStatus").asText());
        assertTrue(Instant.parse(follow.path("conversationExpiresAt").asText()).isAfter(firstExpiry));

        var afterFirst = history(session);
        assertEquals(1, afterFirst.size());
        var card = afterFirst.get(0);
        assertEquals(rootId, card.path("id").asLong());
        assertEquals("CLARIFY", card.path("kind").asText());
        assertEquals("ACTIVE", card.path("conversationStatus").asText());
        assertEquals(1, card.path("turns").size());
        assertEquals("东校区", card.at("/turns/0/text").asText());
        assertEquals("ANSWERED", card.at("/turns/0/kind").asText());

        // 继续在原卡片里追问：仍挂在同一个根会话下
        var corrected = ask(session, Map.of("text", "西校区", "replyTo", follow.path("id").asLong()));
        assertEquals(rootId, corrected.path("conversationId").asLong());
        var cardAfterSecond = history(session).get(0);
        assertEquals(1, history(session).size());
        assertEquals(2, cardAfterSecond.path("turns").size());
        assertEquals("西校区", cardAfterSecond.at("/turns/1/text").asText());
    }

    @Test void expiredConversationRejectsFollowUpAndShowsEndedInHistory() throws Exception {
        var session = student();
        var root = ask(session, Map.of("text", "校园卡去哪里补办？"));
        long rootId = root.path("id").asLong();
        db.update("UPDATE question_conversation SET expires_at = DATEADD('MINUTE', -1, CURRENT_TIMESTAMP) WHERE id = ?", rootId);

        api.perform(post("/api/v1/questions").session(session).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("text", "东校区", "replyTo", rootId))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("对话已结束，请重新提问。"));

        var card = history(session).get(0);
        assertEquals("ENDED", card.path("conversationStatus").asText());
        assertEquals("EXPIRED", card.path("conversationEndReason").asText());
        assertFalse(card.path("conversationEndedAt").isNull());
        assertTrue(card.path("turns").isEmpty());
    }

    @Test void endingConversationIsManualIdempotentAndOwned() throws Exception {
        var session = student();
        long rootId = ask(session, Map.of("text", "学生证怎么补办")).path("id").asLong();
        String endPath = "/api/v1/questions/" + rootId + "/conversation/end";

        api.perform(post(endPath).session(student()).contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
        api.perform(post(endPath).session(session).contentType("application/json").content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENDED"))
                .andExpect(jsonPath("$.endReason").value("USER"))
                .andExpect(jsonPath("$.endedAt").exists());
        api.perform(post(endPath).session(session).contentType("application/json").content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENDED"));

        api.perform(post("/api/v1/questions").session(session).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("text", "东校区", "replyTo", rootId))))
                .andExpect(status().isConflict());
        api.perform(get("/api/v1/questions").session(session))
                .andExpect(jsonPath("$[0].conversationStatus").value("ENDED"))
                .andExpect(jsonPath("$[0].conversationEndReason").value("USER"));
    }

    @Test void streamingFollowUpStaysInConversation() throws Exception {
        var session = student();
        long rootId = ask(session, Map.of("text", "校园卡去哪里补办？")).path("id").asLong();
        var result = api.perform(post("/api/v1/questions/stream").session(session)
                        .accept(MediaType.TEXT_EVENT_STREAM).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("text", "东校区", "replyTo", rootId))))
                .andExpect(request().asyncStarted()).andReturn();
        api.perform(asyncDispatch(result)).andExpect(status().isOk());
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("\"type\":\"done\""), body);
        assertTrue(body.contains("\"conversationId\":" + rootId), body);
        var card = history(session).get(0);
        assertEquals(1, card.path("turns").size());
        assertEquals("ANSWERED", card.at("/turns/0/kind").asText());
    }

    @Test void followUpContextKeepsEarlierConstraints() {
        assertEquals("怎么申请奖学金 我是本科生",
                QuestionController.conversationContext(List.of("怎么申请奖学金", "我是本科生")));
        assertEquals("校园卡去哪里补办？ 东校区",
                QuestionController.conversationContext(List.of("校园卡去哪里补办？", "东校区")));
        assertEquals("校园卡去哪里补办？ 东校区",
                QuestionController.conversationContext(List.of("校园卡去哪里补办？", "东校区", "谢谢")));
    }
}
