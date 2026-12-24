package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.KnowledgeVersion;
import com.campus.desk.knowledge.AskContext;
import com.campus.desk.knowledge.SemanticFallback;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagSemanticFallbackTest {
    private static final class StubGateway implements RagGateway {
        boolean enabled = true;
        List<Hit> hits = List.of();
        String reply = "生成的回答[1]";
        List<Integer> cited = List.of(1);
        boolean answerFails;
        boolean streamFailsAfterToken;
        boolean streamSilently;
        boolean answerMustNotBeCalled;
        boolean judge = true;
        boolean judgeCalled;
        String lastSearch;
        String lastQuestion;
        String lastProfile;
        String lastJudgeQuestion;
        List<Context> lastContexts = List.of();

        @Override public boolean enabled() { return enabled; }
        @Override public boolean healthy() { return enabled; }
        @Override public List<Hit> search(String query) { lastSearch = query; return hits; }
        @Override public Answer answer(String question, List<Context> contexts) {
            if (answerMustNotBeCalled) throw new AssertionError("不应调用生成");
            if (answerFails) throw new RagUnavailableException("answer 503");
            lastQuestion = question;
            lastContexts = contexts;
            return new Answer(reply, cited, "rag", 1200);
        }
        @Override public boolean judge(String question, List<Context> contexts, String profile) {
            judgeCalled = true;
            lastJudgeQuestion = question;
            lastProfile = profile;
            return judge;
        }
        @Override public Answer answer(String question, List<Context> contexts, String profile) {
            lastProfile = profile;
            return answer(question, contexts);
        }
        @Override public Answer answerStream(String question, List<Context> contexts, String profile, Consumer<String> onToken) {
            lastProfile = profile;
            return answerStream(question, contexts, onToken);
        }
        @Override public Answer answerStream(String question, List<Context> contexts, Consumer<String> onToken) {
            if (answerMustNotBeCalled) throw new AssertionError("不应调用生成");
            lastQuestion = question;
            lastContexts = contexts;
            if (answerFails) throw new RagUnavailableException("answer 503");
            if (streamFailsAfterToken) {
                onToken.accept("先挂失");
                throw new RagUnavailableException("stream 503");
            }
            if (!streamSilently) onToken.accept(reply);
            return new Answer(reply, cited, "rag", 1200);
        }
        @Override public IngestResult ingest(KnowledgeVersion version) { return new IngestResult(1, false); }
        @Override public void delete(String versionId) { }
    }

    private static RagGateway.Hit hit() {
        return new RagGateway.Hit("v-card-1", 0, "校园卡挂失与补卡", "先挂失再补办。", 0.78);
    }

    private static JdbcTemplate db() {
        return mock(JdbcTemplate.class);
    }

    @Test void wrapsGeneratedAnswerAsEvidence() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了");
        assertEquals(SemanticFallback.Kind.ANSWERED, outcome.kind());
        assertEquals("知识库 · 校园卡挂失与补卡", outcome.evidence().title());
        assertEquals("v1.0", outcome.evidence().version());
        assertEquals("生成的回答[1]", outcome.evidence().body());
        assertEquals("v-card-1", outcome.evidence().sourceId());
    }

    @Test void longGeneratedAnswerIsNotTruncated() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        String longAnswer = "你需要按照以下步骤申请校级奖学金：先满足基本条件，再准备相关证明材料，最后在规定时间内登录网上服务大厅申报[1]。".repeat(12);
        assertTrue(longAnswer.length() > 500);
        gateway.reply = longAnswer;
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了");
        assertEquals(SemanticFallback.Kind.ANSWERED, outcome.kind());
        assertEquals(longAnswer, outcome.evidence().body());
        assertFalse(outcome.evidence().body().endsWith("…"));
    }

    @Test void evidenceUsesVersionMetadataWhenPresent() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.queryForList(anyString(), anyString())).thenReturn(
            List.of(Map.of("VERSION_NO", "v2.1", "APPLICABILITY", "仅本科生")));
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        var evidence = new RagSemanticFallback(gateway, db).answer("校园卡不见了").evidence();
        assertEquals("v2.1", evidence.version());
        assertEquals("仅本科生", evidence.scope());
    }

    @Test void fallsBackToRetrievedTextWhenGenerationFails() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        gateway.answerFails = true;
        assertEquals("先挂失再补办。", new RagSemanticFallback(gateway, db()).answer("校园卡不见了").evidence().body());
    }

    @Test void noHitsMeansNoEvidence() {
        StubGateway gateway = new StubGateway();
        assertEquals(SemanticFallback.Kind.NONE, new RagSemanticFallback(gateway, db()).answer("今天食堂吃什么").kind());
    }

    @Test void disabledGatewayMeansNoEvidence() {
        StubGateway gateway = new StubGateway();
        gateway.enabled = false;
        gateway.hits = List.of(hit());
        assertEquals(SemanticFallback.Kind.NONE, new RagSemanticFallback(gateway, db()).answer("校园卡不见了").kind());
    }

    @Test void streamingTokensAreForwardedAndEvidenceMatchesFinalAnswer() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        gateway.reply = "先挂失再补卡[1]";
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了", tokens::add);
        assertEquals(List.of("先挂失再补卡[1]"), tokens);
        assertTrue(outcome.evidence().body().startsWith("先挂失再补卡"));
    }

    @Test void failureAfterTokensMeansNoEvidenceInsteadOfMixingExcerpt() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        gateway.streamFailsAfterToken = true;
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了", tokens::add);
        assertEquals(SemanticFallback.Kind.NONE, outcome.kind());
        assertEquals(List.of("先挂失"), tokens);
    }

    @Test void defaultGatewayStreamEmitsWholeAnswerOnce() {
        var tokens = new ArrayList<String>();
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        RagGateway.Answer answer = gateway.answerStream("校园卡不见了", List.of(), tokens::add);
        assertEquals("生成的回答[1]", answer.answer());
        assertEquals(List.of("生成的回答[1]"), tokens);
    }

    @Test void evidenceUsesFirstCitedDocumentWhenTopHitIsNotCited() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-clinic", 0, "校医院就诊与转诊流程", "先去校医院。", 0.78),
            new RagGateway.Hit("v-bachelor", 0, "本科学生请假与考勤管理规定", "本科生请假规定。", 0.73));
        gateway.reply = "本科学生请假应提前申请[2]";
        gateway.cited = List.of(2);
        var outcome = new RagSemanticFallback(gateway, db()).answer("本科生请假审批流程是什么");
        assertEquals("知识库 · 本科学生请假与考勤管理规定", outcome.evidence().title());
        assertEquals("本科学生请假应提前申请[2]", outcome.evidence().body());
    }

    @Test void uncitedAnswerFallsBackToTopHit() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-a", 0, "文档A", "内容A。", 0.7),
            new RagGateway.Hit("v-b", 0, "文档B", "内容B。", 0.6));
        gateway.reply = "回答没有引用标记";
        gateway.cited = List.of();
        assertEquals("知识库 · 文档A", new RagSemanticFallback(gateway, db()).answer("问题").evidence().title());
    }

    @Test void insufficientModelAnswerBecomesNoEvidence() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(new RagGateway.Hit("v-x", 0, "宁波大学关于印发在读证明办理办法的通知", "无关内容。", 0.6));
        gateway.reply = "现有资料不足以回答这个问题。";
        gateway.cited = List.of();
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("在读证明怎么申请", tokens::add);
        assertEquals(SemanticFallback.Kind.NONE, outcome.kind());
        assertEquals(List.of("现有资料不足以回答这个问题。"), tokens);
    }

    @Test void insufficientModelAnswerWithoutStreamedTokensStaysSilent() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(new RagGateway.Hit("v-x", 0, "宁波大学关于印发在读证明办理办法的通知", "无关内容。", 0.6));
        gateway.reply = "现有资料不足以回答这个问题。";
        gateway.cited = List.of();
        gateway.streamSilently = true;
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("在读证明怎么申请", tokens::add);
        assertEquals(SemanticFallback.Kind.NONE, outcome.kind());
        assertTrue(tokens.isEmpty());
    }

    @Test void streamingInsufficientAnswerStillReturnsNoEvidence() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(new RagGateway.Hit("v-x", 0, "缓考申请办理说明", "无关内容。", 0.6));
        gateway.reply = "现有资料不足以回答这个问题。";
        gateway.cited = List.of();
        var outcome = new RagSemanticFallback(gateway, db()).answer("缓考怎么申请", token -> { });
        assertEquals(SemanticFallback.Kind.NONE, outcome.kind());
    }

    @Test void judgeRejectsInsufficientContextsBeforeGenerating() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(hit());
        gateway.judge = false;
        gateway.answerMustNotBeCalled = true;
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了", tokens::add);
        assertEquals(SemanticFallback.Kind.NONE, outcome.kind());
        assertTrue(gateway.judgeCalled);
        assertTrue(tokens.isEmpty());
    }

    @Test void identityAndProfileArePassedToJudgeAndGeneration() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-intl", 0, "关于印发《宁波大学外国来华留学生奖学金管理办法（试行）》的通知", "留学生规定。", 0.71),
            new RagGateway.Hit("v-undergrad", 0, "关于印发《宁波大学本、专科学生奖学金评定办法》的通知", "本科生规定。", 0.70));
        gateway.reply = "按评定办法申请[1]";
        gateway.cited = List.of(1);
        String profile = "姓名：张三；学历层次：本科生；专业：计算机科学与技术";
        var outcome = new RagSemanticFallback(gateway, db()).answer("怎么申请奖学金", token -> { },
                new AskContext(profile, QueryRewriter.Audience.UNDERGRAD, null));
        assertEquals(SemanticFallback.Kind.ANSWERED, outcome.kind());
        assertTrue(gateway.lastSearch.contains("我是本科生"));
        assertEquals(1, gateway.lastContexts.size());
        assertTrue(gateway.lastContexts.get(0).title().contains("本、专科"));
        assertEquals(profile, gateway.lastProfile);
    }

    @Test void negatedIdentityIsStrippedAndInternationalDocumentsAreFilteredOut() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-intl", 0, "关于印发《宁波大学外国来华留学生奖学金管理办法（试行）》的通知", "留学生奖学金规定。", 0.7167),
            new RagGateway.Hit("v-undergrad-a", 0, "关于印发《宁波大学本、专科学生奖学金评定办法》的通知", "本科生奖学金规定。", 0.7012),
            new RagGateway.Hit("v-undergrad-b", 0, "宁波大学关于印发本科学生奖学金评定办法的通知", "奖学金申请条件。", 0.6951));
        gateway.reply = "按评定办法申请[1]";
        gateway.cited = List.of(1);
        var outcome = new RagSemanticFallback(gateway, db()).answer("我是大二的学生，不是外国人，我想要申请校奖学金，我具体要怎么做，准备哪些资料，达成哪些条件？");
        assertEquals(SemanticFallback.Kind.ANSWERED, outcome.kind());
        assertFalse(gateway.lastSearch.contains("不是外国人"));
        assertFalse(gateway.lastSearch.contains("外国人"));
        assertTrue(gateway.lastSearch.contains("我是本科生"));
        assertEquals(2, gateway.lastContexts.size());
        assertTrue(gateway.lastContexts.stream().noneMatch(c -> c.title().contains("留学生")));
        assertTrue(outcome.evidence().title().contains("本、专科"));
    }

    @Test void identityWithoutMatchingDocumentsReturnsRelatedInsteadOfGenerating() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(new RagGateway.Hit("v-intl", 0, "关于印发《宁波大学外国来华留学生奖学金管理办法（试行）》的通知", "留学生奖学金规定。", 0.71));
        gateway.answerMustNotBeCalled = true;
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("我是本科生，怎么申请奖学金", tokens::add);
        assertEquals(SemanticFallback.Kind.RELATED, outcome.kind());
        assertTrue(outcome.message().contains("没有找到适合本科生的办事指引"));
        assertEquals(List.of(outcome.message()), tokens);
    }

    @Test void mixedAudiencesWithoutIdentityAskForClarificationWithOrderedChoices() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-intl", 0, "关于印发《宁波大学外国来华留学生奖学金管理办法（试行）》的通知", "留学生规定。", 0.7066),
            new RagGateway.Hit("v-undergrad", 0, "关于印发《宁波大学本、专科学生奖学金评定办法》的通知", "本科生规定。", 0.7012),
            new RagGateway.Hit("v-grad", 0, "关于印发《宁波大学研究生学业奖学金管理办法》的通知", "研究生规定。", 0.6839));
        gateway.answerMustNotBeCalled = true;
        var tokens = new ArrayList<String>();
        var outcome = new RagSemanticFallback(gateway, db()).answer("怎么申请奖学金", tokens::add);
        assertEquals(SemanticFallback.Kind.CLARIFY, outcome.kind());
        assertEquals(List.of("我是本科生", "我是研究生", "我是留学生"), outcome.choices());
        assertTrue(outcome.message().contains("请先确认你的身份：本科生、研究生、留学生"));
        assertEquals(List.of(outcome.message()), tokens);
    }

    @Test void sameDocumentChunksAreAggregatedInChunkOrderAndHeaderStripped() {
        StubGateway gateway = new StubGateway();
        gateway.hits = List.of(
            new RagGateway.Hit("v-x", 1, "校园卡挂失与补卡", "【校园卡｜校园卡挂失与补卡】\n第二段内容", 0.66),
            new RagGateway.Hit("v-x", 0, "校园卡挂失与补卡", "【校园卡｜校园卡挂失与补卡】\n第一段内容", 0.70),
            new RagGateway.Hit("v-y", 0, "另一文档", "另一文档内容。", 0.60));
        gateway.reply = "回答[1]";
        gateway.cited = List.of(1);
        var outcome = new RagSemanticFallback(gateway, db()).answer("校园卡不见了");
        assertEquals(SemanticFallback.Kind.ANSWERED, outcome.kind());
        assertEquals(2, gateway.lastContexts.size());
        assertEquals("v-x", gateway.lastContexts.get(0).versionId());
        assertEquals("第一段内容\n\n第二段内容", gateway.lastContexts.get(0).text());
        assertEquals("v-y", gateway.lastContexts.get(1).versionId());
    }
}
