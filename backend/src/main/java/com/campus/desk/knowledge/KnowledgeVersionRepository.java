package com.campus.desk.knowledge;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** 已发布知识版本的读取入口；是否可用以数据库实时状态为准（NFR-07）。 */
@Repository
public class KnowledgeVersionRepository {
    private static final String BASE_SQL = """
        SELECT v.id, v.item_id, i.title, i.category, v.version_no, v.status, v.body,
               v.applicability, v.source_title, v.valid_from, v.valid_to
          FROM knowledge_version v
          JOIN knowledge_item i ON i.id = v.item_id
         WHERE v.status = '已发布'
           AND v.valid_from <= CURRENT_DATE
           AND (v.valid_to IS NULL OR v.valid_to >= CURRENT_DATE)
        """;

    private static final RowMapper<KnowledgeVersion> MAPPER = (row, n) -> new KnowledgeVersion(
        row.getString("id"),
        row.getString("item_id"),
        row.getString("title"),
        row.getString("category"),
        row.getString("version_no"),
        row.getString("status"),
        row.getString("body"),
        row.getString("applicability"),
        row.getString("source_title"),
        row.getObject("valid_from", LocalDate.class),
        row.getObject("valid_to", LocalDate.class));

    private final JdbcTemplate db;

    public KnowledgeVersionRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<KnowledgeVersion> findAllPublished() {
        return db.query(BASE_SQL + " ORDER BY v.id", MAPPER);
    }

    /** 学生端按版本 ID 查看一份仍然有效且已发布的参考资料全文。 */
    public KnowledgeVersion findPublishedById(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return findPublishedByIds(List.of(id)).get(id);
    }

    /** 兼容旧回答记录：按标题（可带“知识库 · ”前缀已由调用方去掉）与版本号定位已发布资料。 */
    public KnowledgeVersion findPublishedByTitle(String title, String versionNo) {
        if (title == null || title.isBlank()) {
            return null;
        }
        boolean withVersion = versionNo != null && !versionNo.isBlank();
        String sql = BASE_SQL + " AND i.title = ?" + (withVersion ? " AND v.version_no = ?" : "") + " ORDER BY v.id";
        List<KnowledgeVersion> found = withVersion
                ? db.query(sql, MAPPER, title.strip(), versionNo.strip())
                : db.query(sql, MAPPER, title.strip());
        return found.isEmpty() ? null : found.get(0);
    }

    /** 只返回仍然已发布且有效期内（含 valid_to 当天）的版本。 */
    public Map<String, KnowledgeVersion> findPublishedByIds(Collection<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        String placeholders = ids.stream().map(id -> "?").collect(Collectors.joining(","));
        List<Object> args = List.copyOf(ids);
        return db.query(BASE_SQL + " AND v.id IN (" + placeholders + ")", MAPPER, args.toArray())
            .stream()
            .collect(Collectors.toMap(KnowledgeVersion::id, Function.identity()));
    }
}
