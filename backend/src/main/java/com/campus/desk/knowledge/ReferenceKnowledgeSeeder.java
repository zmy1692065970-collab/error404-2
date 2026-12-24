package com.campus.desk.knowledge;

import com.campus.desk.platform.AuditService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 启动时把 docs/reference 学校规章的提取文本（默认 classpath:reference/reference-knowledge.jsonl.gz）
 * 导入知识库，让 1213 篇参考文档在知识运营台可见、可调整有效期。
 *
 * <p>幂等：已存在的 version_id 跳过；版本 ID 规则与 scripts/ingest_reference.py 一致
 * （ref- + sha1(相对路径)[:16]），与向量库里的切片对齐，启动同步时按内容指纹跳过嵌入。</p>
 *
 * <p>默认有效期 2026-01-01 起、长期有效；分类“学校规章”，适用范围“全校师生”。</p>
 */
@Component
class ReferenceKnowledgeSeeder implements ApplicationRunner, Ordered {
    static final String CATEGORY = "学校规章";
    static final String PREFIX = "ref-";
    static final LocalDate DEFAULT_VALID_FROM = LocalDate.of(2026, 1, 1);
    private static final Logger log = LoggerFactory.getLogger(ReferenceKnowledgeSeeder.class);

    private final JdbcTemplate db;
    private final AuditService audit;
    private final ResourceLoader resources;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final String location;

    ReferenceKnowledgeSeeder(JdbcTemplate db, AuditService audit, ResourceLoader resources, ObjectMapper json,
                            TransactionTemplate tx,
                            @Value("${campus.reference.seed-enabled:true}") boolean enabled,
                            @Value("${campus.reference.seed-resource:classpath:reference/reference-knowledge.jsonl.gz}")
                            String location) {
        this.db = db;
        this.audit = audit;
        this.resources = resources;
        this.json = json;
        this.tx = tx;
        this.enabled = enabled;
        this.location = location;
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        Resource resource = resources.getResource(location);
        if (!resource.exists()) {
            log.info("未找到参考知识种子 {}，跳过导入", location);
            return;
        }
        try {
            int inserted = seed(resource);
            if (inserted > 0) {
                audit.recordBy("system", "SYSTEM", "KNOWLEDGE_REFERENCE_IMPORTED", "KNOWLEDGE_VERSION", "reference",
                    AuditService.RESULT_SUCCESS, "导入学校规章参考文档 " + inserted + " 篇");
                log.info("参考知识导入完成：新增 {} 篇", inserted);
            } else {
                log.info("参考知识已存在，跳过导入");
            }
        } catch (Exception e) {
            log.warn("参考知识导入失败：{}", e.getMessage());
        }
    }

    int seed(Resource resource) throws Exception {
        Set<String> existing = new HashSet<>(db.queryForList("SELECT id FROM knowledge_version", String.class));
        List<Row> pending = new ArrayList<>();
        try (BufferedReader reader = open(resource)) {
            String line;
            int index = 0;
            while ((line = reader.readLine()) != null) {
                index++;
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node = json.readTree(line);
                String path = node.path("path").asText("");
                String text = node.path("text").asText("");
                if (path.isBlank() || text.isBlank()) {
                    continue;
                }
                String versionId = versionId(path);
                if (existing.contains(versionId)) {
                    continue;
                }
                String title = node.path("title").asText("");
                if (title.isBlank()) {
                    title = path;
                }
                pending.add(new Row(versionId, index, truncate(title, 200), text, truncate(path, 200)));
            }
        }
        if (pending.isEmpty()) {
            return 0;
        }
        tx.executeWithoutResult(status -> {
            for (Row row : pending) {
                String itemId = "k-" + row.versionId().substring(PREFIX.length());
                String code = String.format("REF-%04d", row.index());
                db.update("""
                    INSERT INTO knowledge_item(id, code, title, category, owner, published_version_id)
                    VALUES (?,?,?,?,?,?)
                    """, itemId, code, row.title(), CATEGORY, "学校规章导入", row.versionId());
                db.update("""
                    INSERT INTO knowledge_version(id, item_id, version_no, status, body, applicability, source_title,
                                                  valid_from, valid_to)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """, row.versionId(), itemId, "v1.0", "已发布", row.body(), "全校师生", row.sourceTitle(),
                    DEFAULT_VALID_FROM, null);
            }
        });
        return pending.size();
    }

    static String versionId(String path) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(path.getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private BufferedReader open(Resource resource) throws Exception {
        InputStream in = resource.getInputStream();
        String name = resource.getFilename();
        if (name != null && name.endsWith(".gz")) {
            in = new GZIPInputStream(in);
        }
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    private static String truncate(String value, int max) {
        String text = value.strip();
        return text.length() <= max ? text : text.substring(0, max);
    }

    private record Row(String versionId, int index, String title, String body, String sourceTitle) {}
}
