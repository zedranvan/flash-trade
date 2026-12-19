package com.demo.task;

import com.demo.mapper.OrderMapper;
import com.demo.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnExpression("'${app.role:all}'.toLowerCase() != 'api'")
public class OrderTimeoutTask {
    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutTask.class);

    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final int expireGraceSeconds;

    public OrderTimeoutTask(
        OrderMapper orderMapper,
        OrderService orderService,
        @Value("${app.order.expire-grace-seconds:30}") int expireGraceSeconds
    ) {
        this.orderMapper = orderMapper;
        this.orderService = orderService;
        this.expireGraceSeconds = Math.max(0, expireGraceSeconds);
    }

    @Scheduled(fixedDelayString = "${app.order.timeout-poll-interval-ms:15000}")
    public void closeExpiredOrders() {
        List<Long> expiredIds = orderMapper.findExpiredOrderIdsWithGrace(expireGraceSeconds);
        for (Long id : expiredIds) {
            try {
                boolean expired = orderService.expireOrder(id);
                if (expired) {
                    log.info("[定時關單] 已自動關閉超時訂單（含 {}s 隱性寬限期）並回補庫存/限購 id={}", expireGraceSeconds, id);
                }
            } catch (Exception e) {
                log.warn("[定時關單] 跳過訂單 id={}, 原因: {}", id, e.getMessage());
            }
        }
    }
}
