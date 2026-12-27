package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.knowledge.SemanticFallback;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChatResolverTest {
    private final Instant now = Instant.parse("2026-12-10T12:00:00Z");
    private final SemanticFallback noSemantic = question -> SemanticFallback.Outcome.none();

    @Test void conflictingSourcesDoNotProduceAnAnswer() {
        var resolver = new ChatResolver((topic, at) -> List.of(
                new Evidence("示例一", "1", "各校区学生", "说明甲"), new Evidence("示例二", "2", "各校区学生", "说明乙")), noSemantic);
        var result = resolver.resolve("宿舍怎么报修", null, now);
        assertEquals("CONFLICT", result.kind());
        assertNull(result.evidence());
    }

    @Test void anUnavailableProviderCanHandOffWithoutInventingEvidence() {
        var resolver = new ChatResolver((topic, at) -> { throw new IllegalStateException("unavailable"); }, noSemantic);
        var result = resolver.resolve("学生证怎么补办", null, now);
        assertEquals("UNAVAILABLE", result.kind());
        assertNull(result.evidence());
    }

    @Test void inapplicableCampusIsNotCited() {
        var resolver = new ChatResolver((topic, at) -> List.of(new Evidence("测试", "1", "东校区", "说明")), noSemantic);
        assertEquals("NO_EVIDENCE", resolver.resolve("西校区", "校园卡去哪里补办？", now).kind());
    }

    @Test void semanticFallbackAnswersWhenRulesMiss() {
        SemanticFallback semantic = question -> SemanticFallback.Outcome.answered(
                new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到校园卡窗口让工作人员处理。"));
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        var result = resolver.resolve("饭卡消磁了怎么办", null, now);
        assertEquals("ANSWERED", result.kind());
        assertEquals("知识库 · 饭卡消磁", result.evidence().title());
        assertEquals("到校园卡窗口让工作人员处理。", result.answer());
        assertTrue(result.choices().isEmpty());
    }

    @Test void semanticFallbackWithoutEvidenceKeepsTheHonestNoEvidence() {
        var resolver = new ChatResolver((topic, at) -> List.of(), question -> SemanticFallback.Outcome.none());
        assertEquals("NO_EVIDENCE", resolver.resolve("饭卡消磁了怎么办", null, now).kind());
    }

    @Test void streamingEmitsRuleAnswerAsToken() {
        var resolver = new ChatResolver((topic, at) -> List.of(new Evidence("示例", "1", "各校区学生", "先联系院系登记")), noSemantic);
        List<String> tokens = new ArrayList<>();
        var result = resolver.resolve("学生证怎么补办", null, now, tokens::add);
        assertEquals("ANSWERED", result.kind());
        assertEquals(List.of("先联系院系登记"), tokens);
    }

    @Test void cardLossPhraseVariantsUseThePublishedGuide() {
        var resolver = new ChatResolver((topic, at) -> List.of(
                new Evidence("校园卡挂失指南", "1", "各校区学生", "先办理挂失。")), noSemantic);
        for (String question : List.of(
                "校园卡丢了怎么办？",
                "校园卡丢了怎么做？",
                "校园卡丢了该如何处理？",
                "校园卡丢了我该怎么办？",
                "饭卡丢了以后要怎么挂失？")) {
            var result = resolver.resolve(question, null, now);
            assertEquals("ANSWERED", result.kind(), question);
            assertEquals("校园卡挂失指南", result.evidence().title(), question);
        }
    }

    @Test void streamingForwardsSemanticTokens() {
        SemanticFallback semantic = new SemanticFallback() {
            @Override public Outcome answer(String question) {
                return Outcome.answered(new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到窗口处理"));
            }

            @Override public Outcome answer(String question, Consumer<String> onToken) {
                onToken.accept("到窗口");
                onToken.accept("处理");
                return Outcome.answered(new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到窗口处理"));
            }
        };
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        List<String> tokens = new ArrayList<>();
        var result = resolver.resolve("饭卡消磁了怎么办", null, now, tokens::add);
        assertEquals("到窗口处理", result.answer());
        assertEquals(List.of("到窗口", "处理"), tokens);
    }

    @Test void streamingEmitsNoEvidenceTextWhenFallbackMisses() {
        var resolver = new ChatResolver((topic, at) -> List.of(), noSemantic);
        List<String> tokens = new ArrayList<>();
        var result = resolver.resolve("饭卡消磁了怎么办", null, now, tokens::add);
        assertEquals("NO_EVIDENCE", result.kind());
        assertEquals(List.of(result.answer()), tokens);
    }

    @Test void clarifyKeepsChoicesAndOriginalQuestionForFollowUp() {
        SemanticFallback semantic = question -> SemanticFallback.Outcome.clarify(
                "这个问题对不同身份的对象有不同规定，请先确认你的身份：本科生、研究生。",
                List.of("我是本科生", "我是研究生"));
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        List<String> tokens = new ArrayList<>();
        var result = resolver.resolve("怎么申请奖学金", null, now, tokens::add);
        assertEquals("CLARIFY", result.kind());
        assertEquals("怎么申请奖学金", result.contextQuestion());
        assertEquals(List.of("我是本科生", "我是研究生"), result.choices());
        assertEquals(List.of(result.answer()), tokens);
    }

    @Test void identityChoiceReplyReusesPreviousQuestionForSemanticFallback() {
        List<String> asked = new ArrayList<>();
        SemanticFallback semantic = question -> {
            asked.add(question);
            return SemanticFallback.Outcome.answered(new Evidence("知识库 · 本科学生奖学金评定办法", "v1.0", "全校师生", "按评定办法申请。"));
        };
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        var result = resolver.resolve("我是本科生", "怎么申请奖学金", now);
        assertEquals("ANSWERED", result.kind());
        assertEquals(List.of("怎么申请奖学金 我是本科生"), asked);
        assertNull(result.contextQuestion());
    }

    @Test void nonIdentityShortReplyIsNotMergedIntoPreviousQuestion() {
        List<String> asked = new ArrayList<>();
        SemanticFallback semantic = question -> {
            asked.add(question);
            return SemanticFallback.Outcome.none();
        };
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        resolver.resolve("你好", "怎么申请奖学金", now);
        assertEquals(List.of("你好"), asked);
    }
}
