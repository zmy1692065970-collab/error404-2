package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.knowledge.SemanticFallback;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 语义兜底实现：检索 → 用命中切片做上下文生成 → 包装成可展示证据。任何异常都退化为"无证据"。 */
@Component
public class RagSemanticFallback implements SemanticFallback {
    private static final Logger log = LoggerFactory.getLogger(RagSemanticFallback.class);
    private static final int EXCERPT_LIMIT = 200;

    private final RagGateway gateway;
    private final JdbcTemplate db;

    public RagSemanticFallback(RagGateway gateway, JdbcTemplate db) {
        this.gateway = gateway;
        this.db = db;
    }

    @Override
    public Optional<Evidence> answer(String question) {
        return answer(question, null);
    }

    @Override
    public Optional<Evidence> answer(String question, Consumer<String> onToken) {
        if (!gateway.enabled()) {
            return Optional.empty();
        }
        List<RagGateway.Hit> hits;
        try {
            hits = gateway.search(question);
        } catch (RagUnavailableException e) {
            log.warn("语义检索不可用，回退到确定性口径: {}", e.getMessage());
            return Optional.empty();
        }
        if (hits == null || hits.isEmpty()) {
            return Optional.empty();
        }
        RagGateway.Hit top = hits.get(0);
        String excerpt = stripHeader(top.text());
        List<RagGateway.Context> contexts = hits.stream()
            .map(hit -> new RagGateway.Context(hit.versionId(), hit.title(), stripHeader(hit.text())))
            .toList();
        AtomicBoolean emitted = new AtomicBoolean(false);
        Consumer<String> tokens = token -> {
            if (token != null && !token.isEmpty()) {
                emitted.set(true);
                if (onToken != null) {
                    onToken.accept(token);
                }
            }
        };
        String text;
        try {
            text = gateway.answerStream(question, contexts, tokens).answer();
        } catch (RagUnavailableException e) {
            if (emitted.get()) {
                // 已经流出一部分内容后失败：不再拼接检索原文，交给上层按无证据处理
                log.warn("流式生成中途失败: {}", e.getMessage());
                return Optional.empty();
            }
            // 生成失败但检索有命中：直接返回命中的原文，避免整段问答失联，也不引入未提供的说法
            log.warn("生成失败，改用检索原文: {}", e.getMessage());
            text = excerpt;
            tokens.accept(text);
        }
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(toEvidence(top, text));
    }

    private Evidence toEvidence(RagGateway.Hit top, String text) {
        String versionNo = "v1.0";
        String applicability = "各校区学生";
        try {
            var meta = db.queryForList(
                "SELECT version_no, applicability FROM knowledge_version WHERE id = ?", top.versionId());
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
        return new Evidence("知识库 · " + top.title(), versionNo, applicability, truncate(text.strip()));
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
