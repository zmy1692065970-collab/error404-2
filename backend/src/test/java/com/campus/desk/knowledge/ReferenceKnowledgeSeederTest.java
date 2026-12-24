package com.campus.desk.knowledge;

import java.sql.Date;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 参考知识启动导入：插入、字段映射、幂等跳过。 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
class ReferenceKnowledgeSeederTest {
    @Autowired ReferenceKnowledgeSeeder seeder;
    @Autowired JdbcTemplate db;

    @BeforeEach
    @AfterEach
    void cleanup() {
        db.update("DELETE FROM knowledge_review WHERE version_id LIKE 'ref-%'");
        db.update("DELETE FROM knowledge_version WHERE id LIKE 'ref-%'");
        db.update("DELETE FROM knowledge_item WHERE code LIKE 'REF-%'");
    }

    @Test
    void importsReferenceDocsOnceAndSkipsExisting() throws Exception {
        ClassPathResource resource = new ClassPathResource("reference-test.jsonl");
        assertEquals(2, seeder.seed(resource));

        String vid = ReferenceKnowledgeSeeder.versionId("docs/reference/测试规章一.doc");
        assertTrue(vid.startsWith("ref-") && vid.length() == 20);
        Map<String, Object> version = db.queryForMap(
            "SELECT i.code, i.title, i.category, i.owner, i.published_version_id,"
                + " v.status, v.version_no, v.applicability, v.source_title, v.valid_from, v.valid_to, v.body"
                + " FROM knowledge_version v JOIN knowledge_item i ON i.id = v.item_id WHERE v.id = ?", vid);
        assertEquals("REF-0001", version.get("CODE"));
        assertEquals("测试规章一", version.get("TITLE"));
        assertEquals("学校规章", version.get("CATEGORY"));
        assertEquals("学校规章导入", version.get("OWNER"));
        assertEquals(vid, version.get("PUBLISHED_VERSION_ID"));
        assertEquals("已发布", version.get("STATUS"));
        assertEquals("v1.0", version.get("VERSION_NO"));
        assertEquals("全校师生", version.get("APPLICABILITY"));
        assertEquals("docs/reference/测试规章一.doc", version.get("SOURCE_TITLE"));
        assertEquals(Date.valueOf("2026-01-01"), version.get("VALID_FROM"));
        assertNull(version.get("VALID_TO"));
        assertTrue(((String) version.get("BODY")).startsWith("第一条 测试用学校规章内容"));

        String vid2 = ReferenceKnowledgeSeeder.versionId("docs/reference/sub/测试规章二.docx");
        Map<String, Object> second = db.queryForMap(
            "SELECT code, title FROM knowledge_item WHERE published_version_id = ?", vid2);
        assertEquals("REF-0002", second.get("CODE"));
        assertEquals("测试规章二", second.get("TITLE"));

        // 再跑一次：已存在，全部跳过
        assertEquals(0, seeder.seed(resource));
        assertEquals(2, db.queryForObject(
            "SELECT COUNT(*) FROM knowledge_version WHERE id LIKE 'ref-%'", Long.class));
    }
}
