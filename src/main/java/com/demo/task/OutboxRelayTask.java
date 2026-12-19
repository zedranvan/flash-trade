package com.demo.task;

import com.demo.service.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.role:all}'.toLowerCase() != 'api'")
public class OutboxRelayTask {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelayTask.class);

    private final OutboxService outboxService;
    private final boolean enabled;

    public OutboxRelayTask(
        OutboxService outboxService,
        @Value("${app.outbox.enabled:true}") boolean enabled
    ) {
        this.outboxService = outboxService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:5000}")
    public void pollAndDispatch() {
        if (!enabled) {
            return;
        }
        try {
            int count = outboxService.processPendingBatch(20);
            if (count > 0) {
                log.info("[Outbox 排程] 本批次成功消費 {} 條非同步事件", count);
            }
        } catch (Exception e) {
            log.warn("[Outbox 排程] 輪詢異常: {}", e.getMessage());
        }
    }
}
