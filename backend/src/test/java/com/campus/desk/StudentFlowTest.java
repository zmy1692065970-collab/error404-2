package com.campus.desk;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class StudentFlowTest {
    @Autowired MockMvc api;

    @Test void answersWithEvidenceAndKeepsHistoryPrivate() throws Exception {
        api.perform(get("/api/v1/questions")).andExpect(status().isUnauthorized());
        var student = signIn();
        api.perform(post("/api/v1/questions").session(student).contentType("application/json")
                .content("{\"text\":\"校园卡丢了怎么办？\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.source").isString());
        api.perform(get("/api/v1/questions").session(student)).andExpect(jsonPath("$[0].text").value("校园卡丢了怎么办？"));
        api.perform(get("/api/v1/questions").session(signIn())).andExpect(jsonPath("$").isEmpty());
    }

    @Test void unknownQuestionCanBeSubmittedToStaff() throws Exception {
        var student = signIn();
        api.perform(post("/api/v1/questions").session(student).contentType("application/json")
                .content("{\"text\":\"我的申请进展如何？\"}"))
            .andExpect(jsonPath("$.source").doesNotExist());
        api.perform(post("/api/v1/tickets").session(student).contentType("application/json")
                .content("{\"text\":\"请协助核实申请进度\",\"department\":\"学生事务\",\"consent\":true}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("待受理"));
        api.perform(get("/api/v1/tickets").session(student)).andExpect(jsonPath("$[0].department").value("学生事务"));
        api.perform(get("/api/v1/tickets").session(signIn())).andExpect(jsonPath("$").isEmpty());
    }

    private MockHttpSession signIn() throws Exception {
        var result = api.perform(post("/api/v1/demo-session")).andExpect(status().isNoContent()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
