package com.campus.desk;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class StudentFlowTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;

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
                .content("{\"text\":\"请协助核实申请进度\",\"department\":\"学生事务中心\",\"consent\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("待受理"))
            .andExpect(jsonPath("$.createdAt").isNotEmpty());
        api.perform(get("/api/v1/tickets").session(student)).andExpect(jsonPath("$[0].department").value("学生事务中心"));
        api.perform(get("/api/v1/tickets").session(signIn())).andExpect(jsonPath("$").isEmpty());
    }

    @Test void legacyDepartmentLabelIsNormalizedForCachedClients() throws Exception {
        var student = signIn();
        api.perform(post("/api/v1/tickets").session(student).contentType("application/json")
                .content("{\"text\":\"旧版页面提交部门兼容性验证\",\"department\":\"后勤\",\"consent\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.department").value("后勤保障处"));
    }

    @Test void submittedTicketIsVisibleOnlyToAgentOfThatDepartment() throws Exception {
        var student = signIn();
        api.perform(post("/api/v1/tickets").session(student).contentType("application/json")
                .content("{\"text\":\"人工咨询在客服工作台可见性验证\",\"department\":\"学生事务中心\",\"consent\":true}"))
            .andExpect(status().isCreated());

        String visible = api.perform(get("/api/v1/tickets/staff").session(staffLogin("agent03")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(visible.contains("人工咨询在客服工作台可见性验证"));
        assertTrue(visible.contains("学生事务中心"));

        String otherDepartment = api.perform(get("/api/v1/tickets/staff").session(staffLogin("agent02")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(otherDepartment.contains("人工咨询在客服工作台可见性验证"));

        api.perform(get("/api/v1/tickets/staff").session(student)).andExpect(status().isForbidden());
        api.perform(get("/api/v1/tickets/staff").session(staffLogin("staff01"))).andExpect(status().isForbidden());
        api.perform(get("/api/v1/tickets/staff")).andExpect(status().isUnauthorized());
    }

    private MockHttpSession staffLogin(String username) throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("username", username, "password", "staff123"))))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession signIn() throws Exception {
        return TestStudents.register(api);
    }
}
