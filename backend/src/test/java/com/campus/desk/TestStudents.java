package com.campus.desk;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class TestStudents {
    public static MockHttpSession register(MockMvc api) throws Exception {
        String code = "s" + UUID.randomUUID().toString().substring(0, 8);
        var request = new ObjectMapper().writeValueAsBytes(Map.of("username", code, "password", "student-test-123"));
        return (MockHttpSession) api.perform(post("/api/v1/auth/register").contentType("application/json").content(request))
                .andExpect(status().isCreated()).andReturn().getRequest().getSession(false);
    }
}
