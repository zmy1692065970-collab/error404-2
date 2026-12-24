package com.campus.desk.knowledge.rag;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QueryRewriterTest {
    @Test void stripsNegatedIdentityAndKeepsPositiveIdentity() {
        String rewritten = QueryRewriter.rewrite("我是大二的学生，不是外国人，我想要申请校奖学金，我具体要怎么做？");
        assertFalse(rewritten.contains("不是外国人"));
        assertFalse(rewritten.contains("外国人"));
        assertTrue(rewritten.contains("我是本科生"));
        assertEquals(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.identityOf("我是大二的学生，不是外国人，我想要申请校奖学金"));
    }

    @Test void identityDetectionHandlesCommonWording() {
        assertEquals(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.identityOf("我是本科生"));
        assertEquals(QueryRewriter.Audience.GRADUATE, QueryRewriter.identityOf("我是研二学生"));
        assertEquals(QueryRewriter.Audience.INTERNATIONAL, QueryRewriter.identityOf("我是留学生"));
        assertEquals(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.identityOf("本科学生怎么请假"));
        assertNull(QueryRewriter.identityOf("怎么申请奖学金"));
        assertNull(QueryRewriter.identityOf("我是本科生也是研究生"));
        assertNull(QueryRewriter.identityOf("我不是留学生"));
    }

    @Test void rewriteAddsCanonicalIdentityWhenMissing() {
        assertEquals("大一怎么选课 我是本科生", QueryRewriter.rewrite("大一怎么选课"));
        assertEquals("我是本科生怎么申请奖学金", QueryRewriter.rewrite("我是本科生怎么申请奖学金"));
        assertEquals("不是研究生", QueryRewriter.rewrite("不是研究生"));
    }

    @Test void audienceOfTitleClassifiesDocuments() {
        assertEquals(QueryRewriter.Audience.INTERNATIONAL, QueryRewriter.audienceOfTitle("关于印发《宁波大学外国来华留学生奖学金管理办法（试行）》的通知"));
        assertEquals(QueryRewriter.Audience.GRADUATE, QueryRewriter.audienceOfTitle("关于印发《宁波大学研究生学业奖学金管理办法》的通知"));
        assertEquals(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.audienceOfTitle("关于印发《宁波大学本、专科学生奖学金评定办法》的通知"));
        assertEquals(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.audienceOfTitle("宁波大学关于印发本科学生奖学金评定办法的通知"));
        assertEquals(QueryRewriter.Audience.GENERAL, QueryRewriter.audienceOfTitle("校园卡挂失与补卡"));
    }

    @Test void orderedKeepsUndergradGraduateInternationalOrder() {
        assertEquals(
            List.of(QueryRewriter.Audience.UNDERGRAD, QueryRewriter.Audience.GRADUATE, QueryRewriter.Audience.INTERNATIONAL),
            QueryRewriter.ordered(Set.of(QueryRewriter.Audience.INTERNATIONAL, QueryRewriter.Audience.GRADUATE, QueryRewriter.Audience.UNDERGRAD)));
    }
}
