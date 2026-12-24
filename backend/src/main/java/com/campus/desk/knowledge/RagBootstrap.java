package com.campus.desk.knowledge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import com.campus.desk.knowledge.rag.RagGateway;

/** 启动时把已发布知识同步进向量库（幂等：内容未变则跳过）。失败只告警，不阻断启动。 */
@Component
@Order(10)
class RagBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(RagBootstrap.class);

    private final RagGateway rag;
    private final KnowledgeVersionRepository versions;
    private final boolean ingestOnStartup;

    RagBootstrap(RagGateway rag, KnowledgeVersionRepository versions,
                 @Value("${campus.rag.ingest-on-startup:true}") boolean ingestOnStartup) {
        this.rag = rag;
        this.versions = versions;
        this.ingestOnStartup = ingestOnStartup;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!rag.enabled() || !ingestOnStartup) {
            return;
        }
        if (!rag.healthy()) {
            log.warn("RAG 侧车未就绪，跳过启动入库（问答将走降级）");
            return;
        }
        int ok = 0;
        int skipped = 0;
        for (KnowledgeVersion version : versions.findAllPublished()) {
            try {
                var result = rag.ingest(version);
                if (result.skipped()) {
                    skipped++;
                } else {
                    ok++;
                    log.info("已入库 {}（{} 片）", version.id(), result.chunks());
                }
            } catch (RuntimeException e) {
                log.warn("入库失败 {}：{}", version.id(), e.getMessage());
            }
        }
        log.info("RAG 启动入库完成：新建 {}，未变 {}",
            ok, skipped);
    }
}
