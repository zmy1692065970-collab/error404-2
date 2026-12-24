package com.campus.desk.knowledge.admin;

import com.campus.desk.knowledge.KnowledgeVersion;
import com.campus.desk.knowledge.rag.RagGateway;
import com.campus.desk.knowledge.rag.RagUnavailableException;
import com.campus.desk.platform.AuditService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 知识条目审核发布流水线（K01~K07）。
 *
 * <p>状态机：草稿 → 待审核 → 已发布 → 已下架；待审核可撤回回草稿，审核不通过回草稿并留原因。
 * 发布切换在单个事务内完成，且发布前先做检索入库，入库失败整体回滚（ST-K09）。
 * 工作人员同时具备编写与审核能力，但“提交人/编写人不能审核自己的条目”，审核必须由另一位工作人员完成（BR-06）。
 * 操作人身份由成员 A 的登录会话提供（{@code /api/v1/auth/staff/login}）；每次关键状态变更与拒绝
 * 在同事务内写入全局审计事件（BR-15）。
 */
@Service
public class KnowledgeAdminService {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeAdminService.class);

    public static final String DRAFT = "草稿";
    public static final String PENDING = "待审核";
    public static final String PUBLISHED = "已发布";
    public static final String OFFLINE = "已下架";
    /** 单条正文上限：对齐 RAG 侧车默认的 RAG_MAX_BODY，导入整篇规章时不会在检索入库阶段被截断。 */
    public static final int MAX_BODY_CHARS = 20000;

    private static final List<String> CATEGORIES = List.of("校园卡", "教务", "后勤", "学生事务", "学校规章", "其他");
    private static final String ROW_SQL = """
        SELECT v.id, v.item_id, i.code, i.title, i.category, i.owner, v.version_no, v.status, v.body,
               v.applicability, v.source_title, v.valid_from, v.valid_to, v.updated_at,
               (SELECT r.actor FROM knowledge_review r
                 WHERE r.version_id = v.id AND r.action = '提交审核'
                 ORDER BY r.id DESC LIMIT 1) AS submitter
          FROM knowledge_version v JOIN knowledge_item i ON i.id = v.item_id
        """;

    public record Actor(String user, String role) {
        private static final java.util.Set<String> STAFF_ROLES =
            java.util.Set.of("STAFF");

        /** 工作人员：既可以编写条目，也可以审核别人的条目。 */
        boolean staff() { return STAFF_ROLES.contains(role); }
    }

    public record DraftForm(String title, String category, String body, String applicability,
                            String sourceTitle, LocalDate validFrom, LocalDate validTo) {}

    public record VersionView(String versionId, String itemId, String code, String title, String category,
                              String versionNo, String status, String body, String applicability,
                              String sourceTitle, LocalDate validFrom, LocalDate validTo, String owner,
                              String submitter, LocalDateTime updatedAt) {}

    /** 知识运营台分页列表（1213 篇参考文档需要分页与关键词筛选）。 */
    public record PageView(List<VersionView> items, long total, int page, int size) {}

    /** 调整有效期：已发布条目可直接改有效期（不改正文，无需重新嵌入）。 */
    public record ValidForm(LocalDate validFrom, LocalDate validTo) {}

    public record ReviewView(long id, String versionId, String title, String action, String actor,
                             String role, String note, LocalDateTime createdAt) {}

    private record Row(String id, String itemId, String code, String title, String category, String owner,
                       String versionNo, String status, String body, String applicability,
                       String sourceTitle, LocalDate validFrom, LocalDate validTo, String submitter,
                       LocalDateTime updatedAt) {}

    private final JdbcTemplate db;
    private final RagGateway rag;
    private final AuditService audit;

    KnowledgeAdminService(JdbcTemplate db, RagGateway rag, AuditService audit) {
        this.db = db;
        this.rag = rag;
        this.audit = audit;
    }

    // ---------- 查询 ----------

    public List<VersionView> list(String status) {
        boolean filtered = status != null && !status.isBlank();
        String where = filtered ? " WHERE v.status = ?" : "";
        Object[] args = filtered ? new Object[] {status} : new Object[0];
        return db.query(ROW_SQL + where + " ORDER BY v.updated_at DESC, v.id",
            (row, n) -> view(mapRow(row)), args);
    }

    public PageView page(String status, String keyword, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, 100));
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND v.status = ?");
            args.add(status.strip());
        }
        String q = keyword == null ? "" : keyword.strip();
        if (!q.isEmpty()) {
            String like = "%" + q.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (LOWER(i.title) LIKE ? ESCAPE '\\' OR LOWER(i.code) LIKE ? ESCAPE '\\'"
                + " OR LOWER(COALESCE(v.source_title, '')) LIKE ? ESCAPE '\\')");
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long total = db.queryForObject("SELECT COUNT(*) FROM knowledge_version v JOIN knowledge_item i"
            + " ON i.id = v.item_id" + where, Long.class, args.toArray());
        List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add(safePage * safeSize);
        List<VersionView> items = db.query(ROW_SQL + where + " ORDER BY v.updated_at DESC, v.id LIMIT ? OFFSET ?",
            (row, n) -> view(mapRow(row)), pageArgs.toArray());
        return new PageView(items, total == null ? 0 : total, safePage, safeSize);
    }

    public List<ReviewView> reviews() {
        return db.query("""
            SELECT r.id, r.version_id, COALESCE(i.title, r.version_id) AS title, r.action, r.actor, r.role,
                   r.note, r.created_at
              FROM knowledge_review r
              LEFT JOIN knowledge_version v ON v.id = r.version_id
              LEFT JOIN knowledge_item i ON i.id = v.item_id
             ORDER BY r.id DESC
            """, (row, n) -> new ReviewView(
            row.getLong("id"), row.getString("version_id"), row.getString("title"), row.getString("action"),
            row.getString("actor"), row.getString("role"), row.getString("note"),
            row.getTimestamp("created_at").toLocalDateTime()));
    }

    // ---------- K01：新建草稿 ----------

    @Transactional
    public VersionView create(Actor actor, DraftForm form) {
        requireRole(actor.staff(), "只有工作人员可以新建知识条目");
        DraftForm clean = validate(form);
        String itemId = "k-" + UUID.randomUUID().toString().substring(0, 8);
        String versionId = "v-" + UUID.randomUUID().toString().substring(0, 8);
        long seq = count() + 1;
        db.update("INSERT INTO knowledge_item(id, code, title, category, owner) VALUES (?,?,?,?,?)",
            itemId, "K-" + String.format("%02d", seq), clean.title(), clean.category(), actor.user());
        db.update("""
            INSERT INTO knowledge_version(id, item_id, version_no, status, body, applicability, source_title,
                                          valid_from, valid_to)
            VALUES (?,?,?,?,?,?,?,?,?)
            """, versionId, itemId, "v1.0", DRAFT, clean.body(), clean.applicability(), clean.sourceTitle(),
            clean.validFrom(), clean.validTo());
        record(versionId, "新建", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_CREATED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, clean.title());
        return load(versionId);
    }

    /**
     * 人工客服把已回复的咨询单整理成知识条目初稿，并直接提交审核。
     * 条目归属与提交人为该客服所在账号；审核仍由另一位工作人员在知识运营台完成。
     */
    @Transactional
    public VersionView proposeFromTicket(Actor actor, DraftForm form, String ticketId) {
        requireRole(actor != null && "AGENT".equals(actor.role()), "只有人工客服可以申请知识入库");
        String source = trim(ticketId);
        if (source == null || source.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少来源咨询单");
        }
        DraftForm clean = validate(form);
        String itemId = "k-" + UUID.randomUUID().toString().substring(0, 8);
        String versionId = "v-" + UUID.randomUUID().toString().substring(0, 8);
        long seq = count() + 1;
        db.update("INSERT INTO knowledge_item(id, code, title, category, owner) VALUES (?,?,?,?,?)",
            itemId, "K-" + String.format("%02d", seq), clean.title(), clean.category(), actor.user());
        db.update("""
            INSERT INTO knowledge_version(id, item_id, version_no, status, body, applicability, source_title,
                                          valid_from, valid_to)
            VALUES (?,?,?,?,?,?,?,?,?)
            """, versionId, itemId, "v1.0", PENDING, clean.body(), clean.applicability(), clean.sourceTitle(),
            clean.validFrom(), clean.validTo());
        record(versionId, "新建（客服整理提交）", actor, "来源咨询单 #" + source);
        record(versionId, "提交审核", actor, "来源咨询单 #" + source);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_PROPOSED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, clean.title() + "（来源咨询单 #" + source + "）");
        return load(versionId);
    }

    /** 草稿可编辑；待审核/已发布不能直接改，避免绕过审核（BR-06）。 */
    @Transactional
    public VersionView update(Actor actor, String versionId, DraftForm form) {
        requireRole(actor.staff(), "只有工作人员可以修改知识条目");
        Row row = lock(versionId);
        if (!DRAFT.equals(row.status()) && !OFFLINE.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有草稿或已下架的版本可以修改");
        }
        DraftForm clean = validate(form);
        db.update("UPDATE knowledge_version SET status=?, body=?, applicability=?, source_title=?, valid_from=?, "
                + "valid_to=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
            DRAFT, clean.body(), clean.applicability(), clean.sourceTitle(), clean.validFrom(), clean.validTo(), versionId);
        db.update("UPDATE knowledge_item SET title=?, category=? WHERE id=?", clean.title(), clean.category(), row.itemId());
        record(versionId, "修改草稿", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_DRAFT_UPDATED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, clean.title());
        return load(versionId);
    }

    // ---------- K02/K03：提交与撤回 ----------

    @Transactional
    public VersionView submit(Actor actor, String versionId) {
        requireRole(actor.staff(), "只有工作人员可以提交审核");
        Row row = lock(versionId);
        if (!DRAFT.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有草稿可以提交审核");
        }
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", PENDING, versionId);
        record(versionId, "提交审核", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_SUBMITTED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, row.title());
        return load(versionId);
    }

    @Transactional
    public VersionView withdraw(Actor actor, String versionId) {
        requireRole(actor.staff(), "只有工作人员可以撤回");
        Row row = lock(versionId);
        if (!PENDING.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有待审核的版本可以撤回");
        }
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", DRAFT, versionId);
        record(versionId, "撤回", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_WITHDRAWN", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, row.title());
        return load(versionId);
    }

    // ---------- K05：审核通过并发布 ----------

    @Transactional
    public VersionView approve(Actor actor, String versionId) {
        requireRole(actor.staff(), "只有工作人员可以审批");
        Row row = lock(versionId);
        if (!PENDING.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有待审核的版本可以审批");
        }
        if (actor.user().equals(row.owner()) || actor.user().equals(row.submitter())) {
            audit.deniedBy(actor.user(), actor.role(), "KNOWLEDGE_REVIEW", "KNOWLEDGE_VERSION", versionId,
                "不能审核自己编写或提交的条目");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "不能审核自己编写或提交的条目，请由另一位工作人员审核");
        }
        if (row.validTo() != null && row.validTo().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "有效期已过期，不能发布");
        }
        List<String> previous = db.queryForList(
            "SELECT id FROM knowledge_version WHERE item_id=? AND status=?", String.class, row.itemId(), PUBLISHED);
        // 发布前先入库：失败则事务回滚，状态与检索两边都不变（ST-K09）
        syncIngest(row);
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE item_id=? AND status=?",
            OFFLINE, row.itemId(), PUBLISHED);
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", PUBLISHED, versionId);
        db.update("UPDATE knowledge_item SET published_version_id=? WHERE id=?", versionId, row.itemId());
        for (String old : previous) {
            dropFromIndex(old);
        }
        record(versionId, "审核通过并发布", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_APPROVED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, row.title());
        return load(versionId);
    }

    // ---------- K06：驳回 ----------

    @Transactional
    public VersionView reject(Actor actor, String versionId, String reason) {
        requireRole(actor.staff(), "只有工作人员可以驳回");
        Row row = lock(versionId);
        if (!PENDING.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有待审核的版本可以驳回");
        }
        if (actor.user().equals(row.owner()) || actor.user().equals(row.submitter())) {
            audit.deniedBy(actor.user(), actor.role(), "KNOWLEDGE_REVIEW", "KNOWLEDGE_VERSION", versionId,
                "不能驳回自己编写或提交的条目");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "不能审核自己编写或提交的条目，请由另一位工作人员审核");
        }
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", DRAFT, versionId);
        String note = reason == null || reason.isBlank() ? "未填写驳回原因" : reason.strip();
        record(versionId, "驳回", actor, note);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_REJECTED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, note);
        return load(versionId);
    }

    // ---------- K07：下架 ----------

    @Transactional
    public VersionView offline(Actor actor, String versionId) {
        requireRole(actor.staff(), "只有工作人员可以下架");
        Row row = lock(versionId);
        if (!PUBLISHED.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有已发布的版本可以下架");
        }
        db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", OFFLINE, versionId);
        db.update("UPDATE knowledge_item SET published_version_id=NULL WHERE id=? AND published_version_id=?",
            row.itemId(), versionId);
        dropFromIndex(versionId);
        record(versionId, "下架", actor, null);
        audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_OFFLINED", "KNOWLEDGE_VERSION", versionId,
            AuditService.RESULT_SUCCESS, row.title());
        return load(versionId);
    }

    // ---------- 调整有效期（不修改正文，无需走审核流水） ----------

    /**
     * 调整知识版本的有效期。草稿/已下架直接更新；已发布立即生效并同步检索元数据；
     * 已发布且新的失效日期早于今天时自动转为已下架并移出检索索引。
     */
    @Transactional
    public VersionView updateValidity(Actor actor, String versionId, ValidForm form) {
        requireRole(actor.staff(), "只有工作人员可以调整有效期");
        Row row = lock(versionId);
        if (PENDING.equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "待审核的版本请先撤回再调整有效期");
        }
        if (form == null || form.validFrom() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少生效日期");
        }
        LocalDate from = form.validFrom();
        LocalDate to = form.validTo();
        if (to != null && to.isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "有效期结束不能早于开始");
        }
        db.update("UPDATE knowledge_version SET valid_from=?, valid_to=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
            from, to, versionId);
        Row updated = loadRow(versionId);
        if (PUBLISHED.equals(row.status()) && to != null && to.isBefore(LocalDate.now())) {
            db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", OFFLINE, versionId);
            db.update("UPDATE knowledge_item SET published_version_id=NULL WHERE id=? AND published_version_id=?",
                row.itemId(), versionId);
            dropFromIndex(versionId);
            record(versionId, "调整有效期并到期下架", actor, "有效期 " + from + " ~ " + to);
            audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_VALIDITY_UPDATED", "KNOWLEDGE_VERSION", versionId,
                AuditService.RESULT_SUCCESS, "调整有效期并到期下架：" + from + " ~ " + to);
        } else {
            if (PUBLISHED.equals(row.status())) {
                syncIngest(updated);
            }
            record(versionId, "调整有效期", actor, "有效期 " + from + " ~ " + (to == null ? "长期" : to));
            audit.recordBy(actor.user(), actor.role(), "KNOWLEDGE_VALIDITY_UPDATED", "KNOWLEDGE_VERSION", versionId,
                AuditService.RESULT_SUCCESS, "有效期 " + from + " ~ " + (to == null ? "长期" : to));
        }
        return load(versionId);
    }

    // ---------- 到期下架 ----------

    /** 把 valid_to 早于今天的已发布版本下线；返回处理条数。定时任务与演示按钮共用。 */
    @Transactional
    public int expireOverdue() {
        List<Row> overdue = db.query(ROW_SQL
                + " WHERE v.status = ? AND v.valid_to IS NOT NULL AND v.valid_to < CURRENT_DATE",
            (row, n) -> mapRow(row), PUBLISHED);
        for (Row row : overdue) {
            db.update("UPDATE knowledge_version SET status=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", OFFLINE, row.id());
            db.update("UPDATE knowledge_item SET published_version_id=NULL WHERE id=? AND published_version_id=?",
                row.itemId(), row.id());
            dropFromIndex(row.id());
            record(row.id(), "到期自动下架", new Actor("system", "SYSTEM"),
                "有效期截止 " + row.validTo());
            audit.recordBy("system", "SYSTEM", "KNOWLEDGE_EXPIRED", "KNOWLEDGE_VERSION", row.id(),
                AuditService.RESULT_SUCCESS, "有效期截止 " + row.validTo());
        }
        if (!overdue.isEmpty()) {
            log.info("到期下架 {} 条", overdue.size());
        }
        return overdue.size();
    }

    // ---------- 内部 ----------

    private void syncIngest(Row row) {
        if (!rag.enabled()) {
            log.info("RAG 未启用，跳过发布入库 {}", row.id());
            return;
        }
        try {
            var result = rag.ingest(new KnowledgeVersion(row.id(), row.itemId(), row.title(), row.category(),
                row.versionNo(), PUBLISHED, row.body(), row.applicability(), row.sourceTitle(),
                row.validFrom(), row.validTo()));
            log.info("发布入库 {}（{} 片，skipped={}）", row.id(), result.chunks(), result.skipped());
        } catch (RagUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "检索准备失败，发布已回滚：" + e.getMessage(), e);
        }
    }

    private void dropFromIndex(String versionId) {
        if (!rag.enabled()) {
            return;
        }
        try {
            rag.delete(versionId);
        } catch (RagUnavailableException e) {
            // 索引清理失败不阻断状态变更：检索侧有有效期兜底，重启时也会重新全量同步
            log.warn("删除索引失败 {}：{}", versionId, e.getMessage());
        }
    }

    private void record(String versionId, String action, Actor actor, String note) {
        db.update("INSERT INTO knowledge_review(version_id, action, actor, role, note) VALUES (?,?,?,?,?)",
            versionId, action, actor.user(), actor.role(), note);
    }

    private long count() {
        Long n = db.queryForObject("SELECT COUNT(*) FROM knowledge_item", Long.class);
        return n == null ? 0 : n;
    }

    private Row lock(String versionId) {
        List<String> ids = db.queryForList("SELECT item_id FROM knowledge_version WHERE id=? FOR UPDATE",
            String.class, versionId);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "知识版本不存在");
        }
        return loadRow(versionId);
    }

    private Row loadRow(String versionId) {
        return db.query(ROW_SQL + " WHERE v.id = ?", (row, n) -> mapRow(row), versionId).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "知识版本不存在"));
    }

    private VersionView load(String versionId) {
        return view(loadRow(versionId));
    }

    private static VersionView view(Row row) {
        return new VersionView(row.id(), row.itemId(), row.code(), row.title(), row.category(), row.versionNo(),
            row.status(), row.body(), row.applicability(), row.sourceTitle(), row.validFrom(), row.validTo(),
            row.owner(), row.submitter(), row.updatedAt());
    }

    private static Row mapRow(java.sql.ResultSet row) throws java.sql.SQLException {
        return new Row(row.getString("id"), row.getString("item_id"), row.getString("code"), row.getString("title"),
            row.getString("category"), row.getString("owner"), row.getString("version_no"), row.getString("status"),
            row.getString("body"), row.getString("applicability"), row.getString("source_title"),
            row.getObject("valid_from", LocalDate.class), row.getObject("valid_to", LocalDate.class),
            row.getString("submitter"),
            row.getTimestamp("updated_at") == null ? null : row.getTimestamp("updated_at").toLocalDateTime());
    }

    private static DraftForm validate(DraftForm form) {
        if (form == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少请求内容");
        }
        String title = trim(form.title());
        String category = trim(form.category());
        String body = trim(form.body());
        if (title == null || title.length() < 2 || title.length() > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "标题需为 2~120 个字符");
        }
        if (category == null || !CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分类不合法：" + category);
        }
        if (body == null || body.length() < 5 || body.length() > MAX_BODY_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "正文需为 5~" + MAX_BODY_CHARS + " 个字符");
        }
        String applicability = trim(form.applicability());
        String sourceTitle = trim(form.sourceTitle());
        if (applicability != null && applicability.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "适用范围不能超过 500 个字符");
        }
        if (sourceTitle != null && sourceTitle.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "来源不能超过 200 个字符");
        }
        LocalDate from = form.validFrom() == null ? LocalDate.now() : form.validFrom();
        if (form.validTo() != null && form.validTo().isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "有效期结束不能早于开始");
        }
        return new DraftForm(title, category, body, applicability, sourceTitle,
            from, form.validTo());
    }

    private static void requireRole(boolean allowed, String message) {
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        return text.isEmpty() ? null : text;
    }
}
