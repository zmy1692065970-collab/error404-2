package com.campus.desk;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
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
class AccountTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;

    @Test void registrationLogoutAndLoginRecoverOnlyTheOwnersHistory() throws Exception {
        var credentials = json.writeValueAsBytes(Map.of("username", "s123456", "password", "test-pass-42"));
        var register = api.perform(post("/api/v1/auth/register").contentType("application/json").content(credentials))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("s123456")).andReturn();
        var session = (MockHttpSession) register.getRequest().getSession(false);
        api.perform(post("/api/v1/questions").session(session).contentType("application/json").content(json.writeValueAsBytes(Map.of("text","宿舍怎么报修")))).andExpect(status().isOk());
        api.perform(post("/api/v1/auth/logout").session(session).contentType("application/json")).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
        api.perform(get("/api/v1/questions")).andExpect(status().isUnauthorized());
        api.perform(post("/api/v1/auth/register").contentType("application/json").content(credentials)).andExpect(status().isConflict());
        api.perform(post("/api/v1/auth/login").contentType("application/json").content(json.writeValueAsBytes(Map.of("username","s123456","password","badpassword")))).andExpect(status().isUnauthorized());
        var login = api.perform(post("/api/v1/auth/login").contentType("application/json").content(credentials)).andExpect(status().isOk()).andReturn();
        var returning = (MockHttpSession) login.getRequest().getSession(false);
        api.perform(get("/api/v1/auth/me").session(returning)).andExpect(jsonPath("$.username").value("s123456"));
        api.perform(get("/api/v1/questions").session(returning)).andExpect(jsonPath("$[0].text").value("宿舍怎么报修"));
        api.perform(get("/api/v1/questions").session(TestStudents.register(api))).andExpect(jsonPath("$").isEmpty());
    }
}
