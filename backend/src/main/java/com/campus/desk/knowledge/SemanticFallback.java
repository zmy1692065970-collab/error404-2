package com.campus.desk.knowledge;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import java.util.List;
import java.util.function.Consumer;

/**
 * 语义兜底：确定性规则（{@code ChatResolver#topic}）没有命中时，交给本地模型在知识库里找证据。
 * 实现方不得编造证据；除了"找到了证据"，还可以返回"需要澄清身份"或"只找到可能相关的文件"。
 */
public interface SemanticFallback {
    enum Kind { ANSWERED, CLARIFY, RELATED, NONE }

    record Outcome(Kind kind, Evidence evidence, String message, List<String> choices) {
        public Outcome {
            choices = choices == null ? List.of() : List.copyOf(choices);
        }

        public static Outcome answered(Evidence evidence) {
            return new Outcome(Kind.ANSWERED, evidence, null, List.of());
        }

        public static Outcome clarify(String message, List<String> choices) {
            return new Outcome(Kind.CLARIFY, null, message, choices);
        }

        public static Outcome related(String message) {
            return new Outcome(Kind.RELATED, null, message, List.of());
        }

        public static Outcome none() {
            return new Outcome(Kind.NONE, null, null, List.of());
        }
    }

    Outcome answer(String question);

    /** 带上提问者背景（学生资料与当前对话记忆）的语义回答。 */
    default Outcome answer(String question, Consumer<String> onToken, AskContext context) {
        return answer(question, onToken);
    }

    /** 流式版本：默认一次性返回后把答复文本（或澄清/相关提示）回调给 onToken。 */
    default Outcome answer(String question, Consumer<String> onToken) {
        Outcome outcome = answer(question);
        if (onToken == null) return outcome;
        String text = outcome.kind() == Kind.ANSWERED
                ? (outcome.evidence() == null ? null : outcome.evidence().body())
                : outcome.message();
        if (text != null && !text.isBlank()) onToken.accept(text);
        return outcome;
    }
}
