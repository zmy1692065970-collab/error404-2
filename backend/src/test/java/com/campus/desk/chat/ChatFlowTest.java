package com.campus.desk.chat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import com.campus.desk.DemoGuideFixtures;
import org.springframework.context.annotation.Import;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(DemoGuideFixtures.class)
class ChatFlowTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;

    private MockHttpSession student() throws Exception {
        return com.campus.desk.TestStudents.register(api);
    }

    private JsonNode ask(MockHttpSession session, Map<String, ?> data) throws Exception {
        var response = api.perform(post("/api/v1/questions").session(session).contentType("application/json")
                .content(json.writeValueAsBytes(data))).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    @Test void politeVariantIncludesVersionAndPreservesHistoricalCitation() throws Exception {
        var session = student();
        var reply = ask(session, Map.of("text", "你好，请问我的饭卡不见了，该怎么办呀？"));
        assertEquals("ANSWERED", reply.path("kind").asText());
        assertEquals("v1.0", reply.at("/evidence/version").asText());
        assertFalse(reply.path("answeredAt").asText().isBlank());
        api.perform(get("/api/v1/questions").session(session)).andExpect(jsonPath("$[0].evidence.title").value(reply.at("/evidence/title").asText()));
    }

    @Test void campusChoiceIsOwnedAndCanBeCorrected() throws Exception {
        var session = student();
        var question = ask(session, Map.of("text", "校园卡去哪里补办？"));
        assertEquals("CLARIFY", question.path("kind").asText());
        long id = question.path("id").asLong();
        var east = ask(session, Map.of("text", "东校区", "replyTo", id));
        assertEquals("东校区", east.at("/evidence/scope").asText());
        var west = ask(session, Map.of("text", "西校区", "replyTo", east.path("id").asLong()));
        assertEquals("西校区", west.at("/evidence/scope").asText());
        api.perform(post("/api/v1/questions").session(student()).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("text","东校区","replyTo",id)))).andExpect(status().isNotFound());
    }

    @Test void unsupportedDetailsAndPersonalRequestsHaveNoCitation() throws Exception {
        var session = student();
        assertEquals("NO_EVIDENCE", ask(session, Map.of("text", "补校园卡具体收费多少？")).path("kind").asText());
        assertEquals("OUT_OF_SCOPE", ask(session, Map.of("text", "帮我查一下我的余额")).path("kind").asText());
    }

    @Test void feedbackIsOwnedAndReplacesPriorVote() throws Exception {
        var session = student();
        long id = ask(session, Map.of("text", "学生证怎么补办")).path("id").asLong();
        String path = "/api/v1/questions/" + id + "/feedback";
        for (String value : new String[]{"HELPFUL", "INCORRECT", "INCORRECT"}) {
            api.perform(post(path).session(session).contentType("application/json").content(json.writeValueAsBytes(Map.of("value",value))))
                    .andExpect(status().isNoContent());
        }
        api.perform(post(path).session(student()).contentType("application/json").content(json.writeValueAsBytes(Map.of("value","HELPFUL"))))
                .andExpect(status().isNotFound());
        api.perform(get("/api/v1/questions").session(session)).andExpect(jsonPath("$[0].feedback").value("INCORRECT"));
    }

    @Test void feedbackDetailIsSavedAndCanBeCleared() throws Exception {
        var session = student();
        long id = ask(session, Map.of("text", "学生证怎么补办")).path("id").asLong();
        String path = "/api/v1/questions/" + id + "/feedback";

        api.perform(post(path).session(session).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("value", "INCORRECT", "detail", "补办地点写得不够清楚"))))
                .andExpect(status().isNoContent());
        api.perform(get("/api/v1/questions").session(session))
                .andExpect(jsonPath("$[0].feedbackDetail").value("补办地点写得不够清楚"));

        // 只更新反馈类型时，不覆盖已经填写的补充说明
        api.perform(post(path).session(session).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("value", "INCOMPLETE"))))
                .andExpect(status().isNoContent());
        api.perform(get("/api/v1/questions").session(session))
                .andExpect(jsonPath("$[0].feedback").value("INCOMPLETE"))
                .andExpect(jsonPath("$[0].feedbackDetail").value("补办地点写得不够清楚"));

        api.perform(post(path).session(student()).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("value", "INCOMPLETE", "detail", "其他人的反馈"))))
                .andExpect(status().isNotFound());

        api.perform(post(path).session(session).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("value", "INCOMPLETE", "detail", ""))))
                .andExpect(status().isNoContent());
        api.perform(get("/api/v1/questions").session(session)).andExpect(jsonPath("$[0].feedbackDetail").doesNotExist());
    }

    @Test void streamingQuestionEmitsTokenAndDoneEventsAndPersistsHistory() throws Exception {
        var session = student();
        var result = api.perform(post("/api/v1/questions/stream").session(session)
                        .accept(org.springframework.http.MediaType.TEXT_EVENT_STREAM)
                        .contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("text", "学生证怎么补办"))))
                .andExpect(request().asyncStarted())
                .andReturn();
        api.perform(asyncDispatch(result)).andExpect(status().isOk());
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.contains("data: {") && body.contains("\"type\":\"token\""), body);
        assertTrue(body.contains("先联系所在院系"), body);
        assertTrue(body.contains("\"type\":\"done\""), body);
        assertTrue(body.contains("\"kind\":\"ANSWERED\""), body);
        api.perform(get("/api/v1/questions").session(session)).andExpect(jsonPath("$[0].text").value("学生证怎么补办"));
    }

    @Test void streamingRequiresLoginAndValidBody() throws Exception {
        api.perform(post("/api/v1/questions/stream").contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("text", "学生证怎么补办"))))
                .andExpect(status().isUnauthorized());
        api.perform(post("/api/v1/questions/stream").session(student()).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("text", "   "))))
                .andExpect(status().isBadRequest());
    }
}
