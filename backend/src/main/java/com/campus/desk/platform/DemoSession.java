package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;

@RestController
public class DemoSession {
    @PostMapping("/api/v1/demo-session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void enter(HttpSession session) {
        if (session.getAttribute("student") == null) {
            session.setAttribute("student", UUID.randomUUID().toString());
        }
    }

    public static String student(HttpSession session) {
        if (session.getAttribute("student") instanceof String id) return id;
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }

    public static String requiredText(String text) {
        if (text == null || text.isBlank() || text.strip().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return text.strip();
    }
}
