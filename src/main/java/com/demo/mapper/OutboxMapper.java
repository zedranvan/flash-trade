package com.demo.mapper;

import com.demo.model.OutboxEvent;
import com.demo.model.PaymentWebhookLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OutboxMapper {
    Long insertEvent(
        @Param("aggregateType") String aggregateType,
        @Param("aggregateId") String aggregateId,
        @Param("eventType") String eventType,
        @Param("payload") String payload,
        @Param("maxRetries") int maxRetries
    );

    List<OutboxEvent> claimPendingBatch(@Param("limit") int limit);

    int markProcessed(@Param("id") Long id);

    int scheduleRetry(
        @Param("id") Long id,
        @Param("retryCount") int retryCount,
        @Param("backoffSeconds") int backoffSeconds,
        @Param("lastError") String lastError
    );

    int markDeadLetter(
        @Param("id") Long id,
        @Param("retryCount") int retryCount,
        @Param("lastError") String lastError
    );

    int retryDeadLetter(@Param("id") Long id);

    OutboxEvent findEventById(@Param("id") Long id);

    List<OutboxEvent> findEvents(
        @Param("status") String status,
        @Param("limit") int limit,
        @Param("offset") int offset
    );

    long countEvents(@Param("status") String status);

    PaymentWebhookLog findWebhookByWebhookId(@Param("webhookId") String webhookId);

    Long insertWebhookLog(
        @Param("webhookId") String webhookId,
        @Param("orderId") Long orderId,
        @Param("paymentNo") String paymentNo,
        @Param("eventType") String eventType,
        @Param("handlingResult") String handlingResult,
        @Param("rawPayload") String rawPayload
    );

    List<PaymentWebhookLog> findRecentWebhooks(@Param("limit") int limit);
}
