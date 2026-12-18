package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.knowledge.SemanticFallback;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChatResolverTest {
    private final Instant now = Instant.parse("2026-12-10T12:00:00Z");
    private final SemanticFallback noSemantic = question -> Optional.empty();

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
        SemanticFallback semantic = question -> Optional.of(new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到校园卡窗口让工作人员处理。"));
        var resolver = new ChatResolver((topic, at) -> List.of(), semantic);
        var result = resolver.resolve("饭卡消磁了怎么办", null, now);
        assertEquals("ANSWERED", result.kind());
        assertEquals("知识库 · 饭卡消磁", result.evidence().title());
        assertEquals("到校园卡窗口让工作人员处理。", result.answer());
    }

    @Test void semanticFallbackWithoutEvidenceKeepsTheHonestNoEvidence() {
        var resolver = new ChatResolver((topic, at) -> List.of(), question -> Optional.empty());
        assertEquals("NO_EVIDENCE", resolver.resolve("饭卡消磁了怎么办", null, now).kind());
    }

    @Test void streamingEmitsRuleAnswerAsToken() {
        var resolver = new ChatResolver((topic, at) -> List.of(new Evidence("示例", "1", "各校区学生", "先联系院系登记")), noSemantic);
        List<String> tokens = new ArrayList<>();
        var result = resolver.resolve("学生证怎么补办", null, now, tokens::add);
        assertEquals("ANSWERED", result.kind());
        assertEquals(List.of("先联系院系登记"), tokens);
    }

    @Test void streamingForwardsSemanticTokens() {
        SemanticFallback semantic = new SemanticFallback() {
            @Override public Optional<Evidence> answer(String question) {
                return Optional.of(new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到窗口处理"));
            }

            @Override public Optional<Evidence> answer(String question, Consumer<String> onToken) {
                onToken.accept("到窗口");
                onToken.accept("处理");
                return Optional.of(new Evidence("知识库 · 饭卡消磁", "v1.0", "各校区学生", "到窗口处理"));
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
}
