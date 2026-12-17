package com.campus.desk.tickets;

import com.campus.desk.platform.PlatformIdentity;
import com.campus.desk.platform.PlatformRole;
import com.campus.desk.platform.PlatformSession;
import com.campus.desk.platform.StaffAccountService;
import com.campus.desk.platform.StudentSession;
import jakarta.servlet.http.HttpSession;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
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
    record Ticket(String id, String text, String department, String status, Instant createdAt) {}
    private final JdbcTemplate db;

    TicketController(JdbcTemplate db) { this.db = db; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Ticket submit(HttpSession session, @RequestBody Submission input) {
        String student = StudentSession.student(session);
        String text = StudentSession.requiredText(input.text());
        // 兼容仍提交旧部门简称的页面缓存：统一转换成规范全称后再入库
        List<String> requested = PlatformSession.departments(input.department());
        if (!input.consent() || requested.size() != 1
                || !StaffAccountService.DEPARTMENTS.contains(requested.get(0))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String department = requested.get(0);
        Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var ticket = new Ticket(UUID.randomUUID().toString(), text, department, "待受理", createdAt);
        db.update("INSERT INTO student_ticket(id,student,summary,department,status,created_at) VALUES (?,?,?,?,?,?)",
            ticket.id(), student, text, ticket.department(), ticket.status(), Timestamp.from(createdAt));
        return ticket;
    }

    /** 学生只能看到自己提交的咨询单。 */
    @GetMapping
    List<Ticket> list(HttpSession session) {
        return db.query("SELECT id,summary,department,status,created_at FROM student_ticket WHERE student=? ORDER BY created_at DESC, id DESC",
            (row, n) -> snapshot(row), StudentSession.student(session));
    }

    /**
     * 人工客服工作台：只返回当前账号被授权部门的咨询单。
     * 角色与授权部门来自服务端会话，不信任客户端传入的部门参数。
     */
    @GetMapping("/staff")
    List<Ticket> staffList(HttpSession session) {
        PlatformIdentity agent = PlatformSession.requireRole(session, PlatformRole.AGENT);
        List<String> departments = agent.departments();
        if (departments.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(",", Collections.nCopies(departments.size(), "?"));
        List<Object> args = new ArrayList<>(departments);
        return db.query("SELECT id,summary,department,status,created_at FROM student_ticket "
                        + "WHERE department IN (" + placeholders + ") ORDER BY created_at DESC, id DESC",
                (row, n) -> snapshot(row), args.toArray());
    }

    private static Ticket snapshot(ResultSet row) throws SQLException {
        Timestamp createdAt = row.getTimestamp("created_at");
        return new Ticket(row.getString(1), row.getString(2), row.getString(3), row.getString(4),
                createdAt == null ? null : createdAt.toInstant());
    }
}
