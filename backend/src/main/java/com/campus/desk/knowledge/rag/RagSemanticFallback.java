package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.knowledge.SemanticFallback;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 语义兜底实现：检索 → 用命中切片做上下文生成 → 包装成可展示证据。任何异常都退化为"无证据"。 */
@Component
public class RagSemanticFallback implements SemanticFallback {
    private static final Logger log = LoggerFactory.getLogger(RagSemanticFallback.class);

    private final RagGateway gateway;

    public RagSemanticFallback(RagGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public Optional<Evidence> answer(String question) {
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
        List<RagGateway.Context> contexts = hits.stream()
            .map(hit -> new RagGateway.Context(hit.versionId(), hit.title(), hit.text()))
            .toList();
        String text;
        try {
            text = gateway.answer(question, contexts).answer();
        } catch (RagUnavailableException e) {
            // 生成失败但检索有命中：直接返回命中的原文，避免整段问答失联，也不引入未提供的说法
            log.warn("生成失败，改用检索原文: {}", e.getMessage());
            text = top.text();
        }
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Evidence("知识库 · " + top.title(), "v1.0", "各校区学生", text.strip()));
    }
}
