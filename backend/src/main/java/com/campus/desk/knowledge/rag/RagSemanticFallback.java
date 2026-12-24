package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.AskContext;
import com.campus.desk.knowledge.SemanticFallback;
import com.campus.desk.knowledge.PublishedGuides.Evidence;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 语义兜底实现：查询改写 → 检索 → 身份校验 → 按文档聚合上下文 → 生成答复。
 * 无证据、需要澄清身份或只找到相关文件时返回相应结果，不编造证据。
 */
@Component
public class RagSemanticFallback implements SemanticFallback {
    private static final Logger log = LoggerFactory.getLogger(RagSemanticFallback.class);
    private static final int EXCERPT_LIMIT = 200;
    private static final int MAX_DOCUMENTS = 3;
    private static final int MAX_CHUNKS_PER_DOCUMENT = 2;
    private static final int PROFILE_LIMIT = 500;
    /** 模型按提示词拒绝回答时的固定口径；命中则视为没有足够证据直接回答。 */
    private static final Pattern INSUFFICIENT = Pattern.compile("不足以回答|无法回答|资料不足|未找到相关|没有找到相关|无法确定");

    private final RagGateway gateway;
    private final JdbcTemplate db;

    public RagSemanticFallback(RagGateway gateway, JdbcTemplate db) {
        this.gateway = gateway;
        this.db = db;
    }

    @Override
    public Outcome answer(String question) {
        return answer(question, null, AskContext.EMPTY);
    }

    @Override
    public Outcome answer(String question, Consumer<String> onToken) {
        return answer(question, onToken, AskContext.EMPTY);
    }

    @Override
    public Outcome answer(String question, Consumer<String> onToken, AskContext context) {
        Consumer<String> tokens = onToken == null ? token -> {} : onToken;
        AskContext ask = context == null ? AskContext.EMPTY : context;
        if (!gateway.enabled()) {
            return Outcome.none();
        }
        String rewritten = QueryRewriter.rewrite(question);
        QueryRewriter.Audience identity = ask.identity() != null ? ask.identity() : QueryRewriter.identityOf(question);
        String searchQuestion = rewritten;
        if (identity != null && !searchQuestion.contains(identity.label())) {
            searchQuestion = searchQuestion.isBlank() ? identity.choice() : searchQuestion + " " + identity.choice();
        }
        String profile = limit(ask.profileSummary(), PROFILE_LIMIT);
        List<RagGateway.Hit> hits;
        try {
            hits = gateway.search(searchQuestion);
        } catch (RagUnavailableException e) {
            log.warn("语义检索不可用，回退到确定性口径: {}", e.getMessage());
            return Outcome.none();
        }
        if (hits == null || hits.isEmpty()) {
            return Outcome.none();
        }

        List<RagGateway.Hit> selected;
        if (identity != null) {
            selected = hits.stream().filter(hit -> {
                QueryRewriter.Audience audience = QueryRewriter.audienceOfTitle(hit.title());
                return audience == identity || audience == QueryRewriter.Audience.GENERAL;
            }).toList();
            if (selected.isEmpty()) {
                String message = "现有资料中没有找到适合" + identity.label() + "的办事指引。你可以补充更具体的事项后再问，或转人工咨询。";
                tokens.accept(message);
                return Outcome.related(message);
            }
        } else {
            Set<QueryRewriter.Audience> audiences = new LinkedHashSet<>();
            for (RagGateway.Hit hit : hits) {
                QueryRewriter.Audience audience = QueryRewriter.audienceOfTitle(hit.title());
                if (audience != QueryRewriter.Audience.GENERAL) audiences.add(audience);
            }
            if (audiences.size() >= 2) {
                List<QueryRewriter.Audience> ordered = QueryRewriter.ordered(audiences);
                String labels = ordered.stream().map(QueryRewriter.Audience::label).collect(Collectors.joining("、"));
                String message = "这个问题对不同身份的对象有不同规定，请先确认你的身份：" + labels + "。";
                List<String> choices = ordered.stream().map(QueryRewriter.Audience::choice).toList();
                tokens.accept(message);
                return Outcome.clarify(message, choices);
            }
            selected = hits;
        }

        List<DocumentContext> documents = aggregate(selected);
        if (documents.isEmpty()) {
            return Outcome.none();
        }
        List<RagGateway.Context> contexts = documents.stream()
                .map(doc -> new RagGateway.Context(doc.versionId(), doc.title(), doc.text()))
                .toList();
        // 先让模型当"资料裁判"：资料只是主题相近、只有关键词或无法直接回答时，不生成答复。
        boolean sufficient;
        try {
            sufficient = gateway.judge(searchQuestion, contexts, profile);
        } catch (RagUnavailableException e) {
            log.warn("资料裁判不可用，放弃语义作答: {}", e.getMessage());
            return Outcome.none();
        }
        if (!sufficient) {
            log.info("资料裁判判定资料不足以回答，放弃生成: {}", question);
            return Outcome.none();
        }
        AtomicBoolean emitted = new AtomicBoolean(false);
        Consumer<String> streamTokens = token -> {
            if (token != null && !token.isEmpty()) {
                emitted.set(true);
                tokens.accept(token);
            }
        };
        String text;
        DocumentContext evidenceDoc = documents.get(0);
        try {
            RagGateway.Answer reply = gateway.answerStream(searchQuestion, contexts, profile, streamTokens);
            text = reply.answer();
            if (text != null && INSUFFICIENT.matcher(text.replaceAll("\\s+", "")).find()) {
                log.info("模型判定现有资料不足，按无证据处理");
                return Outcome.none();
            }
            evidenceDoc = citedDocument(documents, reply.cited());
        } catch (RagUnavailableException e) {
            if (emitted.get()) {
                // 已经流出一部分内容后失败：不再拼接检索原文，交给上层按无证据处理
                log.warn("流式生成中途失败: {}", e.getMessage());
                return Outcome.none();
            }
            // 生成失败但检索有命中：直接返回命中的原文，避免整段问答失联，也不引入未提供的说法
            log.warn("生成失败，改用检索原文: {}", e.getMessage());
            text = truncate(documents.get(0).text());
            tokens.accept(text);
        }
        if (text == null || text.isBlank()) {
            return Outcome.none();
        }
        return Outcome.answered(toEvidence(evidenceDoc, text));
    }

    /** 按文档聚合：同一文档的多个切片合并成一段上下文，再按文档重新编号（[1] 对应第 1 篇文档）。 */
    private record DocumentContext(String versionId, String title, String text, double score) {}

    private static List<DocumentContext> aggregate(List<RagGateway.Hit> hits) {
        Map<String, List<RagGateway.Hit>> grouped = new LinkedHashMap<>();
        for (RagGateway.Hit hit : hits) {
            grouped.computeIfAbsent(hit.versionId(), key -> new ArrayList<>()).add(hit);
        }
        List<DocumentContext> documents = new ArrayList<>();
        for (Map.Entry<String, List<RagGateway.Hit>> entry : grouped.entrySet()) {
            List<RagGateway.Hit> group = new ArrayList<>(entry.getValue());
            group.sort(Comparator.comparingDouble(RagGateway.Hit::score).reversed());
            double bestScore = group.get(0).score();
            String title = group.get(0).title();
            if (group.size() > MAX_CHUNKS_PER_DOCUMENT) {
                group = new ArrayList<>(group.subList(0, MAX_CHUNKS_PER_DOCUMENT));
            }
            group.sort(Comparator.comparingInt(RagGateway.Hit::chunkNo));
            String text = group.stream()
                    .map(hit -> stripHeader(hit.text()))
                    .filter(part -> !part.isBlank())
                    .distinct()
                    .collect(Collectors.joining("\n\n"));
            documents.add(new DocumentContext(entry.getKey(), title, text, bestScore));
        }
        documents.sort(Comparator.comparingDouble(DocumentContext::score).reversed());
        return documents.stream().limit(MAX_DOCUMENTS).toList();
    }

    /** 回答实际引用的文档优先作为展示来源：多个命中一起喂给模型时，Top1 常常不是它用到的那篇。 */
    private static DocumentContext citedDocument(List<DocumentContext> documents, List<Integer> cited) {
        if (cited != null) {
            for (Integer number : cited) {
                if (number != null && number >= 1 && number <= documents.size()) {
                    return documents.get(number - 1);
                }
            }
        }
        return documents.get(0);
    }

    private static String limit(String text, int max) {
        if (text == null) return null;
        String trimmed = text.strip();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private Evidence toEvidence(DocumentContext doc, String text) {
        String versionNo = "v1.0";
        String applicability = "各校区学生";
        try {
            var meta = db.queryForList(
                    "SELECT version_no, applicability FROM knowledge_version WHERE id = ?", doc.versionId());
            if (!meta.isEmpty()) {
                Object no = meta.get(0).get("VERSION_NO");
                Object scope = meta.get(0).get("APPLICABILITY");
                if (no != null && !String.valueOf(no).isBlank()) {
                    versionNo = String.valueOf(no);
                }
                if (scope != null && !String.valueOf(scope).isBlank()) {
                    applicability = String.valueOf(scope);
                }
            }
        } catch (RuntimeException e) {
            log.debug("读取版本元数据失败，使用默认展示值: {}", e.getMessage());
        }
        return new Evidence("知识库 · " + doc.title(), versionNo, applicability, truncate(text.strip()));
    }

    /** 入库时片段带「【分类｜标题】」首行，展示与喂模型前去掉，避免回答里混进内部标记。 */
    private static String stripHeader(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.strip();
        if (trimmed.startsWith("【")) {
            int end = trimmed.indexOf('\n');
            if (end > 0) {
                trimmed = trimmed.substring(end + 1).strip();
            }
        }
        return trimmed;
    }

    private static String truncate(String text) {
        return text.length() <= EXCERPT_LIMIT ? text : text.substring(0, EXCERPT_LIMIT) + "…";
    }
}
