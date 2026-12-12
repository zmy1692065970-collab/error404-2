package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.KnowledgeVersion;
import java.util.List;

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

    IngestResult ingest(KnowledgeVersion version);

    void delete(String versionId);
}
