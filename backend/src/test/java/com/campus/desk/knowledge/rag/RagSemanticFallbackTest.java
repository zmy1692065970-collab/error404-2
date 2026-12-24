package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.KnowledgeVersion;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagSemanticFallbackTest {
    private static RagGateway gateway(boolean enabled, RagGateway.Hit[] hits, boolean answerFails) {
        return new RagGateway() {
            @Override public boolean enabled() { return enabled; }
            @Override public boolean healthy() { return enabled; }
            @Override public List<Hit> search(String query) { return List.of(hits); }
            @Override public Answer answer(String question, List<Context> contexts) {
                if (answerFails) throw new RagUnavailableException("answer 503");
                return new Answer("生成的回答[1]", List.of(1), "rag", 1200);
            }
            @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
            @Override public void delete(String versionId) { }
        };
    }

    private static RagGateway.Hit hit() {
        return new RagGateway.Hit("v-card-1", 0, "校园卡挂失与补卡", "先挂失再补办。", 0.78);
    }

    private static JdbcTemplate db() {
        return mock(JdbcTemplate.class);
    }

    @Test void wrapsGeneratedAnswerAsEvidence() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[] {hit()}, false), db());
        var evidence = fallback.answer("校园卡不见了").orElseThrow();
        assertEquals("知识库 · 校园卡挂失与补卡", evidence.title());
        assertEquals("v1.0", evidence.version());
        assertEquals("生成的回答[1]", evidence.body());
    }

    @Test void evidenceUsesVersionMetadataWhenPresent() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.queryForList(anyString(), anyString())).thenReturn(
            List.of(Map.of("VERSION_NO", "v2.1", "APPLICABILITY", "仅本科生")));
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[] {hit()}, false), db);
        var evidence = fallback.answer("校园卡不见了").orElseThrow();
        assertEquals("v2.1", evidence.version());
        assertEquals("仅本科生", evidence.scope());
    }

    @Test void fallsBackToRetrievedTextWhenGenerationFails() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[] {hit()}, true), db());
        assertEquals("先挂失再补办。", fallback.answer("校园卡不见了").orElseThrow().body());
    }

    @Test void noHitsMeansNoEvidence() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[0], false), db());
        assertTrue(fallback.answer("今天食堂吃什么").isEmpty());
    }

    @Test void disabledGatewayMeansNoEvidence() {
        var fallback = new RagSemanticFallback(gateway(false, new RagGateway.Hit[] {hit()}, false), db());
        assertTrue(fallback.answer("校园卡不见了").isEmpty());
    }

    @Test void streamingTokensAreForwardedAndEvidenceMatchesFinalAnswer() {
        RagGateway streaming = new RagGateway() {
            @Override public boolean enabled() { return true; }
            @Override public boolean healthy() { return true; }
            @Override public List<Hit> search(String query) { return List.of(hit()); }
            @Override public Answer answer(String question, List<Context> contexts) { throw new AssertionError("应走流式"); }
            @Override public Answer answerStream(String question, List<Context> contexts,
                                                 java.util.function.Consumer<String> onToken) {
                onToken.accept("先挂失");
                onToken.accept("再补卡[1]");
                return new Answer("先挂失再补卡[1]", List.of(1), "rag", 120);
            }
            @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
            @Override public void delete(String versionId) { }
        };
        var tokens = new java.util.ArrayList<String>();
        var evidence = new RagSemanticFallback(streaming, db()).answer("校园卡不见了", tokens::add).orElseThrow();
        assertEquals(java.util.List.of("先挂失", "再补卡[1]"), tokens);
        assertTrue(evidence.body().startsWith("先挂失再补卡"));
    }

    @Test void failureAfterTokensMeansNoEvidenceInsteadOfMixingExcerpt() {
        RagGateway failing = new RagGateway() {
            @Override public boolean enabled() { return true; }
            @Override public boolean healthy() { return true; }
            @Override public List<Hit> search(String query) { return List.of(hit()); }
            @Override public Answer answer(String question, List<Context> contexts) { throw new AssertionError("应走流式"); }
            @Override public Answer answerStream(String question, List<Context> contexts,
                                                 java.util.function.Consumer<String> onToken) {
                onToken.accept("先挂失");
                throw new RagUnavailableException("stream 503");
            }
            @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
            @Override public void delete(String versionId) { }
        };
        var tokens = new java.util.ArrayList<String>();
        assertTrue(new RagSemanticFallback(failing, db()).answer("校园卡不见了", tokens::add).isEmpty());
        assertEquals(java.util.List.of("先挂失"), tokens);
    }

    @Test void defaultGatewayStreamEmitsWholeAnswerOnce() {
        var tokens = new java.util.ArrayList<String>();
        RagGateway simple = gateway(true, new RagGateway.Hit[] {hit()}, false);
        RagGateway.Answer answer = simple.answerStream("校园卡不见了", List.of(), tokens::add);
        assertEquals("生成的回答[1]", answer.answer());
        assertEquals(java.util.List.of("生成的回答[1]"), tokens);
    }

    private static RagGateway gatewayReplying(String reply, List<Integer> cited, RagGateway.Hit[] hits) {
        return new RagGateway() {
            @Override public boolean enabled() { return true; }
            @Override public boolean healthy() { return true; }
            @Override public List<Hit> search(String query) { return List.of(hits); }
            @Override public Answer answer(String question, List<Context> contexts) {
                return new Answer(reply, cited, "rag", 120);
            }
            @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
            @Override public void delete(String versionId) { }
        };
    }

    @Test void evidenceUsesFirstCitedDocumentWhenTopHitIsNotCited() {
        var hits = new RagGateway.Hit[] {
            new RagGateway.Hit("v-graduate", 0, "研究生请假管理办法", "研究生请假规定。", 0.74),
            new RagGateway.Hit("v-bachelor", 0, "本科学生请假与考勤管理规定", "本科生请假规定。", 0.73)
        };
        var fallback = new RagSemanticFallback(gatewayReplying("本科学生请假应提前申请[2]", List.of(2), hits), db());
        var evidence = fallback.answer("本科生请假审批流程是什么").orElseThrow();
        assertEquals("知识库 · 本科学生请假与考勤管理规定", evidence.title());
        assertEquals("本科学生请假应提前申请[2]", evidence.body());
    }

    @Test void uncitedAnswerFallsBackToTopHit() {
        var hits = new RagGateway.Hit[] {
            new RagGateway.Hit("v-a", 0, "文档A", "内容A。", 0.7),
            new RagGateway.Hit("v-b", 0, "文档B", "内容B。", 0.6)
        };
        var fallback = new RagSemanticFallback(gatewayReplying("回答没有引用标记", List.of(), hits), db());
        assertEquals("知识库 · 文档A", fallback.answer("问题").orElseThrow().title());
    }

    @Test void insufficientModelAnswerMeansNoEvidence() {
        var hits = new RagGateway.Hit[] {new RagGateway.Hit("v-x", 0, "无关文档", "无关内容。", 0.6)};
        var fallback = new RagSemanticFallback(gatewayReplying("现有资料不足以回答这个问题。", List.of(), hits), db());
        assertTrue(fallback.answer("在读证明怎么申请").isEmpty());
    }

    @Test void streamingInsufficientAnswerStillMeansNoEvidence() {
        RagGateway streaming = new RagGateway() {
            @Override public boolean enabled() { return true; }
            @Override public boolean healthy() { return true; }
            @Override public List<Hit> search(String query) {
                return List.of(new RagGateway.Hit("v-x", 0, "无关文档", "无关内容。", 0.6));
            }
            @Override public Answer answer(String question, List<Context> contexts) { throw new AssertionError("应走流式"); }
            @Override public Answer answerStream(String question, List<Context> contexts,
                                                 java.util.function.Consumer<String> onToken) {
                onToken.accept("现有资料不足以回答这个问题。");
                return new Answer("现有资料不足以回答这个问题。", List.of(), "rag", 90);
            }
            @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
            @Override public void delete(String versionId) { }
        };
        assertTrue(new RagSemanticFallback(streaming, db()).answer("缓考怎么申请", token -> { }).isEmpty());
    }
}
