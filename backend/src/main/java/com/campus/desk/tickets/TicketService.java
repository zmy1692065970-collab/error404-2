package com.campus.desk.tickets;

import com.campus.desk.platform.AuditService;
import com.campus.desk.platform.PlatformIdentity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 人工咨询单状态机与消息流水（成员 B 工单回复闭环）。
 *
 * <p>状态：待受理 → 处理中（客服受理）→ 已回复（客服回复）；已回复 → 处理中（学生追问）；
 * 任意未关闭状态 → 已关闭（学生确认解决）；已关闭 → 待受理（学生重新开启）。
 * 已关闭的咨询单不允许继续发送消息。</p>
 */
@Service
public class TicketService {
    public static final String PENDING = "待受理";
    public static final String PROCESSING = "处理中";
    public static final String REPLIED = "已回复";
    public static final String CLOSED = "已关闭";

    public static final String AUTHOR_STUDENT = "STUDENT";
    public static final String AUTHOR_AGENT = "AGENT";

    public static final String ACT_CREATED = "TICKET_CREATED";
    public static final String ACT_ACCEPTED = "TICKET_ACCEPTED";
    public static final String ACT_REPLIED = "TICKET_REPLIED";
    public static final String ACT_MESSAGE = "TICKET_MESSAGE_SENT";
    public static final String ACT_CLOSED = "TICKET_CLOSED";
    public static final String ACT_REOPENED = "TICKET_REOPENED";
    public static final String TARGET = "TICKET";

    record Ticket(String id, String text, String department, String status, Instant createdAt, Instant updatedAt,
                  int messageCount, String lastMessage, String lastMessageBy) {}
    record Message(long id, String ticketId, String authorKind, String authorName, String body, Instant createdAt) {}
    record Detail(Ticket ticket, List<Message> messages) {}
    record Row(String id, String student, String department, String status) {}

    private static final int MESSAGE_LIMIT = 1000;

    private final JdbcTemplate db;
    private final AuditService audit;
    private final SimpleJdbcInsert insert;

    TicketService(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
        this.insert = new SimpleJdbcInsert(db).withTableName("ticket_message").usingGeneratedKeyColumns("id");
    }

    @Transactional
    public Ticket create(PlatformIdentity student, String text, String department) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var ticket = new Ticket(UUID.randomUUID().toString(), text, department, PENDING, now, now, 0, null, null);
        db.update("INSERT INTO student_ticket(id,student,summary,department,status,created_at,updated_at) VALUES (?,?,?,?,?,?,?)",
                ticket.id(), student.id(), text, department, PENDING, Timestamp.from(now), Timestamp.from(now));
        audit.record(student, ACT_CREATED, TARGET, ticket.id(), AuditService.RESULT_SUCCESS, "提交人工咨询");
        return ticket;
    }

    /** 读取咨询单原始行（含归属学生），不存在返回 404。 */
    public Row row(String id) {
        var rows = db.query("SELECT id,student,department,status FROM student_ticket WHERE id=?",
                (r, n) -> new Row(r.getString(1), r.getString(2), r.getString(3), r.getString(4)), id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    public Detail detail(Row row) {
        Ticket ticket = db.query("SELECT " + snapshotColumns() + " FROM student_ticket t WHERE t.id=?",
                (r, n) -> snapshot(r), row.id()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<Message> messages = db.query(
                "SELECT id,ticket_id,author_kind,author_name,body,created_at FROM ticket_message WHERE ticket_id=? ORDER BY id",
                (r, n) -> new Message(r.getLong("id"), r.getString("ticket_id"), r.getString("author_kind"),
                        r.getString("author_name"), r.getString("body"), instant(r.getTimestamp("created_at"))),
                row.id());
        return new Detail(ticket, messages);
    }

    @Transactional
    public Detail accept(PlatformIdentity agent, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=? AND status=?",
                PROCESSING, Timestamp.from(now), row.id(), PENDING);
        if (updated == 1) {
            audit.record(agent, ACT_ACCEPTED, TARGET, row.id(), AuditService.RESULT_SUCCESS, "客服受理");
            return detail(row);
        }
        Row latest = row(row.id());
        if (PROCESSING.equals(latest.status()) || REPLIED.equals(latest.status())) return detail(latest);
        throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不可受理");
    }

    @Transactional
    public Detail addMessage(PlatformIdentity actor, Row row, boolean agent, String body) {
        Row latest = row(row.id());
        if (CLOSED.equals(latest.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单已关闭，请重新开启后再发送消息");
        }
        String text = requiredMessage(body);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var values = new java.util.HashMap<String, Object>();
        values.put("ticket_id", row.id());
        values.put("author_kind", agent ? AUTHOR_AGENT : AUTHOR_STUDENT);
        values.put("author_id", actor.id());
        values.put("author_name", actor.displayName());
        values.put("body", text);
        values.put("created_at", Timestamp.from(now));
        long messageId = insert.executeAndReturnKey(values).longValue();
        String next = agent ? REPLIED : (REPLIED.equals(latest.status()) ? PROCESSING : latest.status());
        db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=?", next, Timestamp.from(now), row.id());
        audit.record(actor, agent ? ACT_REPLIED : ACT_MESSAGE, TARGET, row.id(), AuditService.RESULT_SUCCESS,
                agent ? "客服回复" : "学生追加消息");
        return detail(row);
    }

    @Transactional
    public Detail close(PlatformIdentity student, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=? AND status<>?",
                CLOSED, Timestamp.from(now), row.id(), CLOSED);
        if (updated == 1) {
            audit.record(student, ACT_CLOSED, TARGET, row.id(), AuditService.RESULT_SUCCESS, "学生确认已解决");
        }
        return detail(row(row.id()));
    }

    @Transactional
    public Detail reopen(PlatformIdentity student, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=? AND status=?",
                PENDING, Timestamp.from(now), row.id(), CLOSED);
        if (updated == 1) {
            audit.record(student, ACT_REOPENED, TARGET, row.id(), AuditService.RESULT_SUCCESS, "学生重新开启");
        }
        return detail(row(row.id()));
    }

    public List<Ticket> listByStudent(String student) {
        return db.query("SELECT " + snapshotColumns() + " FROM student_ticket t WHERE t.student=? "
                        + "ORDER BY COALESCE(t.updated_at,t.created_at) DESC, t.id DESC",
                (r, n) -> snapshot(r), student);
    }

    public List<Ticket> listByDepartments(List<String> departments) {
        if (departments.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(departments.size(), "?"));
        return db.query("SELECT " + snapshotColumns() + " FROM student_ticket t WHERE t.department IN (" + placeholders + ") "
                        + "ORDER BY COALESCE(t.updated_at,t.created_at) DESC, t.id DESC",
                (r, n) -> snapshot(r), departments.toArray());
    }

    private static String snapshotColumns() {
        return "t.id,t.summary,t.department,t.status,t.created_at,t.updated_at,"
                + "(SELECT COUNT(*) FROM ticket_message m WHERE m.ticket_id=t.id) AS message_count,"
                + "(SELECT m.body FROM ticket_message m WHERE m.ticket_id=t.id ORDER BY m.id DESC LIMIT 1) AS last_message,"
                + "(SELECT m.author_name FROM ticket_message m WHERE m.ticket_id=t.id ORDER BY m.id DESC LIMIT 1) AS last_message_by";
    }

    private static Ticket snapshot(ResultSet r) throws SQLException {
        int count = r.getInt("message_count");
        String last = r.getString("last_message");
        return new Ticket(r.getString("id"), r.getString("summary"), r.getString("department"), r.getString("status"),
                instant(r.getTimestamp("created_at")), instant(r.getTimestamp("updated_at")),
                count, last, r.getString("last_message_by"));
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String requiredMessage(String body) {
        if (body == null || body.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "消息内容不能为空");
        String text = body.strip();
        if (text.length() > MESSAGE_LIMIT) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "单条消息不能超过 1000 个字符");
        return text;
    }
}
