package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class StudentSession {
    private StudentSession() {}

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
