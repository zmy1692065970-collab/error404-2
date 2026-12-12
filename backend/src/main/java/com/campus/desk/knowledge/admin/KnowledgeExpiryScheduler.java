package com.campus.desk.knowledge.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 有效期到期自动下架（BR-07 的时效要求）。检索侧还有有效期兜底，这里只负责把状态推进到已下架。 */
@Component
class KnowledgeExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeExpiryScheduler.class);

    private final KnowledgeAdminService service;

    KnowledgeExpiryScheduler(KnowledgeAdminService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 5 3 * * *")
    void expireOverdue() {
        try {
            int expired = service.expireOverdue();
            if (expired > 0) {
                log.info("定时到期下架 {} 条", expired);
            }
        } catch (RuntimeException e) {
            log.warn("到期下架任务失败：{}", e.getMessage());
        }
    }
}
