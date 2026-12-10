package com.campus.desk.tickets;

import com.campus.desk.platform.StudentSession;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/tickets")
class TicketController {
    record Submission(String text, String department, boolean consent) {}
    record Ticket(String id, String text, String department, String status) {}
    private final JdbcTemplate db;

    TicketController(JdbcTemplate db) { this.db = db; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Ticket submit(HttpSession session, @RequestBody Submission input) {
        String student = StudentSession.student(session);
        String text = StudentSession.requiredText(input.text());
        if (!input.consent() || input.department() == null || !List.of("教务", "学生事务", "后勤", "校园卡").contains(input.department())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var ticket = new Ticket(UUID.randomUUID().toString(), text, input.department(), "待受理");
        db.update("INSERT INTO student_ticket(id,student,summary,department,status) VALUES (?,?,?,?,?)",
            ticket.id(), student, text, ticket.department(), ticket.status());
        return ticket;
    }

    @GetMapping
    List<Ticket> list(HttpSession session) {
        return db.query("SELECT id,summary,department,status FROM student_ticket WHERE student=? ORDER BY created_at DESC",
            (row, n) -> new Ticket(row.getString(1), row.getString(2), row.getString(3), row.getString(4)), StudentSession.student(session));
    }
}
