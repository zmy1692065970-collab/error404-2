package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.AskContext;
import com.campus.desk.knowledge.KnowledgeVersion;
import java.util.List;
import java.util.function.Consumer;

/** 与 Python 侧车的契约（HTTP/JSON）。测试用假实现替换，不依赖真实进程。 */
public interface RagGateway {
    record Hit(String versionId, int chunkNo, String title, String text, double score) {}

    record Context(String versionId, String title, String text) {}

    record Answer(String answer, List<Integer> cited, String mode, long latencyMs) {}

    record IngestResult(int chunks, boolean skipped) {}

    boolean enabled();

    boolean healthy();

    List<Hit> search(String query);

    Answer answer(String question, List<Context> contexts);

    /**
     * 资料裁判：判断给定资料是否足以直接、完整回答这个问题（YES/NO）。
     * 默认放行，便于不涉及模型的测试替身；真实实现须调用模型判定。
     */
    default boolean judge(String question, List<Context> contexts, String profile) {
        return true;
    }

    /** 带上提问者背景（仅用于理解身份）的一次性回答。 */
    default Answer answer(String question, List<Context> contexts, String profile) {
        return answer(question, contexts);
    }

    /**
     * 流式生成：模型每产出一段文本就回调 onToken，最终返回完整回答（含引用校验结果）。
     * 默认实现退化为一次性回答，便于测试替身与不支持流式的实现复用。
     */
    default Answer answerStream(String question, List<Context> contexts, Consumer<String> onToken) {
        Answer answer = answer(question, contexts);
        if (answer.answer() != null && !answer.answer().isEmpty() && onToken != null) {
            onToken.accept(answer.answer());
        }
        return answer;
    }

    /** 带上提问者背景的流式回答。 */
    default Answer answerStream(String question, List<Context> contexts, String profile, Consumer<String> onToken) {
        Answer answer = answer(question, contexts, profile);
        if (answer.answer() != null && !answer.answer().isEmpty() && onToken != null) {
            onToken.accept(answer.answer());
        }
        return answer;
    }

    IngestResult ingest(KnowledgeVersion version);

    void delete(String versionId);
}
