package com.campus.desk.tickets;

import com.campus.desk.platform.AuditService;
import com.campus.desk.platform.PlatformIdentity;
import com.campus.desk.platform.StaffAccountService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 人工咨询单状态机与消息流水（成员 D：人工咨询）。
 *
 * <p>待受理 → 处理中（授权部门客服受理）→ 已回复（客服答复）→ 已关闭（学生确认解决）。
 * 学生追问把已回复改为处理中；学生可在未关闭、未撤销时撤销；已关闭可由学生重新开启为待受理。
 * 每次状态写入都以读取到的状态为条件，避免并发操作相互覆盖；终态不可继续写入消息。</p>
 */
@Service
public class TicketService {
    public static final String PENDING = "待受理";
    public static final String PROCESSING = "处理中";
    public static final String REPLIED = "已回复";
    public static final String CLOSED = "已关闭";
    public static final String WITHDRAWN = "已撤销";

    public static final String AUTHOR_STUDENT = "STUDENT";
    public static final String AUTHOR_AGENT = "AGENT";

    public static final String ACT_CREATED = "TICKET_CREATED";
    public static final String ACT_ACCEPTED = "TICKET_ACCEPTED";
    public static final String ACT_REPLIED = "TICKET_REPLIED";
    public static final String ACT_MESSAGE = "TICKET_MESSAGE_SENT";
    public static final String ACT_CLOSED = "TICKET_CLOSED";
    public static final String ACT_REOPENED = "TICKET_REOPENED";
    public static final String ACT_WITHDRAWN = "TICKET_WITHDRAWN";
    public static final String TARGET = "TICKET";

    record Ticket(String id, String text, String department, String status, Instant createdAt, Instant updatedAt,
                  int messageCount, String lastMessage, String lastMessageBy, String lastKind, String priority, Integer rating, boolean transferAllowed, Instant firstReplyAt) {}
    record Message(long id, String ticketId, String authorKind, String authorName, String body, Instant createdAt) {}
    record Note(long id, String author, String body, Instant createdAt) {}
    record Detail(Ticket ticket, List<Message> messages, List<Note> notes) {}
    record Row(String id, String student, String department, String status) {}

    private static final int MESSAGE_LIMIT = 1000;
    private static final int REQUEST_ID_LIMIT = 64;

    private final JdbcTemplate db;
    private final AuditService audit;
    private final SimpleJdbcInsert insert;

    TicketService(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
        this.insert = new SimpleJdbcInsert(db).withTableName("ticket_message").usingGeneratedKeyColumns("id");
    }

    @Transactional
    public Ticket create(PlatformIdentity student, String text, String department, String requestId, boolean transferAllowed) {
        String key = requestId == null || requestId.isBlank() ? UUID.randomUUID().toString() : requestId.strip();
        if (key.length() > REQUEST_ID_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求标识不能超过 64 个字符");
        }
        Row existing = rowByRequest(student.id(), key);
        if (existing != null) return sameSubmission(existing, text, department);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var ticket = new Ticket(UUID.randomUUID().toString(), text, department, PENDING, now, now, 0, null, null, null, "普通", null, transferAllowed, null);
        try {
            db.update("INSERT INTO student_ticket(id,student,summary,department,status,created_at,updated_at,request_id,initial_department,transfer_allowed) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?)",
                    ticket.id(), student.id(), text, department, PENDING, Timestamp.from(now), Timestamp.from(now), key, department, transferAllowed);
        } catch (DuplicateKeyException race) {
            // 同一学生用同一请求标识并发重试：唯一索引只放行一笔，另一笔返回已创建的单据。
            Row winner = rowByRequest(student.id(), key);
            if (winner == null) throw race;
            return sameSubmission(winner, text, department);
        }
        audit.record(student, ACT_CREATED, TARGET, ticket.id(), AuditService.RESULT_SUCCESS, "提交人工咨询");
        return ticket;
    }

    /** 兼容不携带请求标识的旧 API；显式标识才具备跨请求幂等保护。 */
    @Transactional
    public Ticket create(PlatformIdentity student, String text, String department) {
        return create(student, text, department, null, false);
    }

    private Row rowByRequest(String student, String requestId) {
        return db.query("SELECT id,student,department,status FROM student_ticket WHERE student=? AND request_id=?",
                (r, n) -> new Row(r.getString(1), r.getString(2), r.getString(3), r.getString(4)),
                student, requestId).stream().findFirst().orElse(null);
    }

    private Ticket sameSubmission(Row existing, String text, String department) {
        Ticket ticket = detail(existing).ticket();
        if (!ticket.text().equals(text) || !department.equals(db.queryForObject(
                "SELECT COALESCE(initial_department, department) FROM student_ticket WHERE id=?", String.class, existing.id()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该请求标识已用于其他提交，请重新提交");
        }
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
        return new Detail(ticket, messages, List.of());
    }

    @Transactional
    public Detail accept(PlatformIdentity agent, Row row) {
        lockDepartment(row);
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
        Row latest = lockDepartment(row);
        String text = requiredMessage(body);
        requireOpen(latest);
        if (agent && PENDING.equals(latest.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单尚未受理，请先受理后再回复");
        }
        String next = agent ? REPLIED : (REPLIED.equals(latest.status()) ? PROCESSING : latest.status());
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        // 只有读取后状态未变化才提交本次消息；并发关闭/撤回后这里影响 0 行，整个事务随之回滚。
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=? AND status=?",
                next, Timestamp.from(now), row.id(), latest.status());
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单状态已变化，请刷新后重试");
        }
        var values = new java.util.HashMap<String, Object>();
        values.put("ticket_id", row.id());
        values.put("author_kind", agent ? AUTHOR_AGENT : AUTHOR_STUDENT);
        values.put("author_id", actor.id());
        values.put("author_name", actor.displayName());
        values.put("body", text);
        values.put("created_at", Timestamp.from(now));
        long messageId = insert.executeAndReturnKey(values).longValue();
        audit.record(actor, agent ? ACT_REPLIED : ACT_MESSAGE, TARGET, row.id(), AuditService.RESULT_SUCCESS,
                agent ? "客服回复" : "学生追加消息");
        return detail(row);
    }

    @Transactional
    public Detail close(PlatformIdentity student, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? WHERE id=? AND status=?",
                CLOSED, Timestamp.from(now), row.id(), REPLIED);
        if (updated == 1) {
            audit.record(student, ACT_CLOSED, TARGET, row.id(), AuditService.RESULT_SUCCESS, "学生确认已解决");
            return detail(row);
        }
        Row latest = row(row.id());
        if (CLOSED.equals(latest.status())) return detail(latest);
        if (PROCESSING.equals(latest.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请等待客服答复后再确认是否解决");
        }
        if (PENDING.equals(latest.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单尚未受理，暂时不能确认解决");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "当前状态不能确认解决，请刷新后重试");
    }

    @Transactional
    public Detail reopen(PlatformIdentity student, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, rating=NULL, updated_at=? WHERE id=? AND status=?",
                PENDING, Timestamp.from(now), row.id(), CLOSED);
        if (updated == 1) {
            audit.record(student, ACT_REOPENED, TARGET, row.id(), AuditService.RESULT_SUCCESS, "学生重新开启");
            return detail(row);
        }
        if (CLOSED.equals(row(row.id()).status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单状态已变化，请刷新后重试");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "只有已关闭的咨询单可以重新开启");
    }

    /** 学生撤销尚未终结的咨询单；重复撤销返回当前状态且不重复记审计。 */
    @Transactional
    public Detail withdraw(PlatformIdentity student, Row row) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_ticket SET status=?, updated_at=? "
                        + "WHERE id=? AND status NOT IN (?,?)",
                WITHDRAWN, Timestamp.from(now), row.id(), CLOSED, WITHDRAWN);
        if (updated == 1) {
            audit.record(student, ACT_WITHDRAWN, TARGET, row.id(), AuditService.RESULT_SUCCESS, "学生撤销咨询");
            return detail(row);
        }
        Row latest = row(row.id());
        if (WITHDRAWN.equals(latest.status())) return detail(latest);
        if (CLOSED.equals(latest.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已关闭的咨询单不能撤销");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单状态已变化，请刷新后重试");
    }

    // 防止在权限校验后并发转交，导致原部门继续操作。
    private Row lockDepartment(Row expected) {
        Row live = db.queryForObject("SELECT id,student,department,status FROM student_ticket WHERE id=? FOR UPDATE",
                (r,n) -> new Row(r.getString(1), r.getString(2), r.getString(3), r.getString(4)), expected.id());
        if (!expected.department().equals(live.department())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "承接部门已变更，请刷新咨询单");
        }
        return live;
    }

    @Transactional
    public Detail agentDetail(Row row) {
        Row live = lockDepartment(row);
        Detail result = detail(live);
        List<Note> notes = db.query("SELECT id,author_name,body,created_at FROM ticket_note "
                + "WHERE ticket_id=? AND department=? ORDER BY id DESC",
                (r,n) -> new Note(r.getLong(1), r.getString(2), r.getString(3), instant(r.getTimestamp(4))),
                live.id(), live.department());
        return new Detail(result.ticket(), result.messages(), notes);
    }

    @Transactional
    public void note(PlatformIdentity agent, Row row, String body) {
        requireOpen(lockDepartment(row));
        db.update("INSERT INTO ticket_note(ticket_id,department,author_name,body,created_at) VALUES (?,?,?,?,?)",
                row.id(), row.department(), agent.displayName(), requiredMessage(body), Timestamp.from(Instant.now()));
        audit.record(agent, "TICKET_NOTE", TARGET, row.id(), AuditService.RESULT_SUCCESS, "添加部门内部备注");
    }

    @Transactional
    public void prioritize(PlatformIdentity agent, Row row, String priority) {
        requireOpen(lockDepartment(row));
        if (priority == null || !List.of("紧急", "较高", "普通", "较低").contains(priority)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效优先级");
        }
        db.update("UPDATE student_ticket SET priority_label=? WHERE id=?", priority, row.id());
        audit.record(agent, "TICKET_PRIORITY", TARGET, row.id(), AuditService.RESULT_SUCCESS, "优先级调整为" + priority);
    }

    @Transactional
    public void consent(PlatformIdentity student, Row row, boolean allowed) {
        requireOpen(lockDepartment(row));
        db.update("UPDATE student_ticket SET transfer_allowed=? WHERE id=? AND student=?", allowed, row.id(), student.id());
        audit.record(student, "TICKET_CONSENT", TARGET, row.id(), AuditService.RESULT_SUCCESS,
                allowed ? "允许转交一次" : "取消转交授权");
    }

    @Transactional
    public void transfer(PlatformIdentity agent, Row row, String destination, String reason) {
        requireOpen(lockDepartment(row));
        if (destination == null || !StaffAccountService.DEPARTMENTS.contains(destination)
                || destination.equals(row.department())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择其他有效承接部门");
        }
        String text = requiredMessage(reason);
        if (text.length() > 300) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "转交原因最多 300 字");
        Timestamp now = Timestamp.from(Instant.now());
        int moved = db.update("UPDATE student_ticket SET department=?,status=?,updated_at=?,transfer_allowed=FALSE "
                + "WHERE id=? AND transfer_allowed=TRUE", destination, PENDING, now, row.id());
        if (moved != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "学生尚未授权转交，请先征得同意");
        String route = row.department() + " → " + destination;
        db.update("INSERT INTO ticket_message(ticket_id,author_kind,author_id,author_name,body,created_at) VALUES (?,?,?,?,?,?)",
                row.id(), "SYSTEM", agent.id(), "部门转交", route + "。转交原因：" + text, now);
        audit.record(agent, "TICKET_TRANSFER", TARGET, row.id(), AuditService.RESULT_SUCCESS, route);
    }

    @Transactional
    public void rate(PlatformIdentity student, Row row, int stars) {
        if (stars < 1 || stars > 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 1 至 5 星");
        int changed = db.update("UPDATE student_ticket SET rating=? WHERE id=? AND student=? AND status=? AND rating IS NULL",
                stars, row.id(), student.id(), CLOSED);
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "仅可对已关闭的咨询评价一次");
        audit.record(student, "TICKET_RATING", TARGET, row.id(), AuditService.RESULT_SUCCESS, "服务评价 " + stars + " 星");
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
        return "t.id,t.summary,t.department,t.status,t.created_at,t.updated_at,t.priority_label,t.rating,t.transfer_allowed,"
                + "(SELECT m.author_kind FROM ticket_message m WHERE m.ticket_id=t.id ORDER BY m.id DESC LIMIT 1) AS last_kind,"
                + "(SELECT MIN(m.created_at) FROM ticket_message m WHERE m.ticket_id=t.id AND m.author_kind='AGENT') AS first_reply_at,"
                + "(SELECT COUNT(*) FROM ticket_message m WHERE m.ticket_id=t.id) AS message_count,"
                + "(SELECT m.body FROM ticket_message m WHERE m.ticket_id=t.id ORDER BY m.id DESC LIMIT 1) AS last_message,"
                + "(SELECT m.author_name FROM ticket_message m WHERE m.ticket_id=t.id ORDER BY m.id DESC LIMIT 1) AS last_message_by";
    }

    private static Ticket snapshot(ResultSet r) throws SQLException {
        int count = r.getInt("message_count");
        String last = r.getString("last_message");
        return new Ticket(r.getString("id"), r.getString("summary"), r.getString("department"), r.getString("status"),
                instant(r.getTimestamp("created_at")), instant(r.getTimestamp("updated_at")),
                count, last, r.getString("last_message_by"), r.getString("last_kind"),
                r.getString("priority_label"), r.getObject("rating", Integer.class), r.getBoolean("transfer_allowed"),
                instant(r.getTimestamp("first_reply_at")));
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

    private static void requireOpen(Row row) {
        if (CLOSED.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单已关闭，请重新开启后再发送消息");
        }
        if (WITHDRAWN.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询单已撤销，请重新提交新的咨询单");
        }
    }
}
