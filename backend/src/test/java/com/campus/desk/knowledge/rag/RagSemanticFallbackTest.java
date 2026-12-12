package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.KnowledgeVersion;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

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

    @Test void wrapsGeneratedAnswerAsEvidence() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[] {hit()}, false));
        var evidence = fallback.answer("校园卡不见了").orElseThrow();
        assertEquals("知识库 · 校园卡挂失与补卡", evidence.title());
        assertEquals("v1.0", evidence.version());
        assertEquals("生成的回答[1]", evidence.body());
    }

    @Test void fallsBackToRetrievedTextWhenGenerationFails() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[] {hit()}, true));
        assertEquals("先挂失再补办。", fallback.answer("校园卡不见了").orElseThrow().body());
    }

    @Test void noHitsMeansNoEvidence() {
        var fallback = new RagSemanticFallback(gateway(true, new RagGateway.Hit[0], false));
        assertTrue(fallback.answer("今天食堂吃什么").isEmpty());
    }

    @Test void disabledGatewayMeansNoEvidence() {
        var fallback = new RagSemanticFallback(gateway(false, new RagGateway.Hit[] {hit()}, false));
        assertTrue(fallback.answer("校园卡不见了").isEmpty());
    }
}
