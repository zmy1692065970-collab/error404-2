package com.campus.desk.chat;

import com.campus.desk.DemoGuideFixtures;
import com.campus.desk.TestStudents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(DemoGuideFixtures.class)
class ProfileMemoryTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;

    private Map<String, Object> profile(String name, String education) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", name);
        data.put("studentNo", "2024001234");
        data.put("gender", "男");
        data.put("grade", "2024级");
        data.put("education", education);
        data.put("major", "计算机科学与技术");
        data.put("college", "信息科学与工程学院");
        return data;
    }

    private JsonNode ask(MockHttpSession session, Map<String, ?> data) throws Exception {
        var response = api.perform(post("/api/v1/questions").session(session).contentType("application/json")
                .content(json.writeValueAsBytes(data))).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    @Test void profileIsEditableAndAnswersPersonalQuestions() throws Exception {
        var session = TestStudents.register(api);
        var initial = api.perform(get("/api/v1/student/profile").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertEquals("", json.readTree(initial).path("name").asText());

        api.perform(put("/api/v1/student/profile").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(profile("王小明", "本科生"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("王小明"))
                .andExpect(jsonPath("$.studentNo").value("2024001234"))
                .andExpect(jsonPath("$.education").value("本科生"));
        api.perform(get("/api/v1/student/profile").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.major").value("计算机科学与技术"))
                .andExpect(jsonPath("$.grade").value("2024级"));

        var settings = new LinkedHashMap<>(profile("王小明", "本科生"));
        settings.put("gender", "未知");
        api.perform(put("/api/v1/student/profile").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(settings))).andExpect(status().isBadRequest());
        settings = new LinkedHashMap<>(profile("王小明", "本科生"));
        settings.put("studentNo", "2024 001");
        api.perform(put("/api/v1/student/profile").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(settings))).andExpect(status().isBadRequest());
        // 未登录学生身份不能读写资料
        api.perform(get("/api/v1/student/profile")).andExpect(status().isUnauthorized());

        var name = ask(session, Map.of("text", "我叫什么名字？"));
        assertEquals("ANSWERED", name.path("kind").asText());
        assertTrue(name.path("answer").asText().contains("王小明"));
        var who = ask(session, Map.of("text", "你还记得我是谁吗"));
        assertEquals("ANSWERED", who.path("kind").asText());
        assertTrue(who.path("answer").asText().contains("王小明"));
        assertTrue(who.path("answer").asText().contains("本科生"));
        var major = ask(session, Map.of("text", "我的专业是什么"));
        assertTrue(major.path("answer").asText().contains("计算机科学与技术"));
    }

    @Test void conversationMemoryStaysInsideOneConversation() throws Exception {
        var session = TestStudents.register(api);
        var root = ask(session, Map.of("text", "校园卡去哪里补办？"));
        assertEquals("CLARIFY", root.path("kind").asText());
        long rootId = root.path("id").asLong();
        var follow = ask(session, Map.of("text", "东校区", "replyTo", rootId));
        assertEquals("ANSWERED", follow.path("kind").asText());

        var remembered = ask(session, Map.of("text", "你还记得我在哪个校区吗", "replyTo", follow.path("id").asLong()));
        assertEquals("ANSWERED", remembered.path("kind").asText());
        assertTrue(remembered.path("answer").asText().contains("东校区"));
        assertEquals(rootId, remembered.path("conversationId").asLong());

        // 开启新对话后不携带上一次对话的记忆
        var fresh = ask(session, Map.of("text", "你还记得我在哪个校区吗"));
        assertEquals("ANSWERED", fresh.path("kind").asText());
        assertTrue(fresh.path("answer").asText().contains("不确定"));
        assertNotEquals(rootId, fresh.path("conversationId").asLong());
    }
}
