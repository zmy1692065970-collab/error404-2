package com.campus.desk.knowledge;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 语义兜底：确定性规则（{@code ChatResolver#topic}）没有命中时，交给本地模型在知识库里找证据。
 * 返回 empty 表示"没有可用证据"，由调用方继续走原有兜底口径；实现方不得编造证据。
 */
@FunctionalInterface
public interface SemanticFallback {
    Optional<Evidence> answer(String question);

    /** 流式版本：默认一次性回答后把整段文本回调给 onToken。 */
    default Optional<Evidence> answer(String question, Consumer<String> onToken) {
        Optional<Evidence> result = answer(question);
        result.ifPresent(evidence -> {
            if (evidence.body() != null && !evidence.body().isBlank() && onToken != null) {
                onToken.accept(evidence.body());
            }
        });
        return result;
    }
}
