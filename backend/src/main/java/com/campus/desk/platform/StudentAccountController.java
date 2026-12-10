package com.campus.desk.platform;

import java.util.Locale;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
class StudentAccountController {
    record Credentials(String username, String password) {}
    record Student(String username) {}
    private record Account(String id, String hash) {}
    private final JdbcTemplate db;
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());

    StudentAccountController(JdbcTemplate db) { this.db = db; }

    @PostMapping(value = "/register", consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    Student register(@RequestBody Credentials form, HttpServletRequest request) {
        String username = normalize(form.username());
        if (!username.matches("[a-z0-9_]{4,24}") || form.password() == null || form.password().length() < 8 || form.password().length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String id = UUID.randomUUID().toString();
        try {
            db.update("INSERT INTO student_account(id,username,password_hash) VALUES (?,?,?)", id, username, passwords.encode(form.password()));
        } catch (DuplicateKeyException taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return signIn(request, id, username);
    }

    @PostMapping(value = "/login", consumes = "application/json")
    Student login(@RequestBody Credentials form, HttpServletRequest request) {
        String username = normalize(form.username());
        if (form.password() == null || form.password().length() > 128 || username.length() > 24) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var accounts = db.query("SELECT id,password_hash FROM student_account WHERE username=?",
                (row,n) -> new Account(row.getString(1), row.getString(2)), username);
        var account = accounts.stream().findFirst().orElse(new Account(null, dummyHash));
        if (!passwords.matches(form.password(), account.hash()) || account.id() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return signIn(request, account.id(), username);
    }

    @GetMapping("/me")
    Student me(HttpSession session) {
        StudentSession.student(session);
        return new Student((String) session.getAttribute("username"));
    }

    @PostMapping(value = "/logout", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    private static String normalize(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    private static Student signIn(HttpServletRequest request, String id, String username) {
        var session = request.getSession();
        request.changeSessionId();
        session.setAttribute("student", id);
        session.setAttribute("username", username);
        return new Student(username);
    }
}
