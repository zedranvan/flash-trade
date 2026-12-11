package com.demo.service;

import com.demo.mapper.AuditLogMapper;
import com.demo.model.AdminAuditLog;
import com.demo.model.PageResult;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 非同步操作審計服務：使用獨立有界線程池與 DiscardOldestPolicy 落庫，確保審計不阻塞主業務鏈路且不觸發 OOM。
 */
@Service
public class AuditLogService {
    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditLogMapper auditLogMapper;
    private final ThreadPoolExecutor auditExecutor;

    public AuditLogService(AuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
        this.auditExecutor = new ThreadPoolExecutor(
            1,
            2,
            30L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256),
            r -> {
                Thread t = new Thread(r, "audit-log-writer");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy()
        );
    }

    public void recordAsync(
        Long operatorId,
        String operatorName,
        String action,
        String targetType,
        String targetId,
        String detail,
        long durationMs
    ) {
        auditExecutor.execute(() -> {
            try {
                auditLogMapper.insertLog(operatorId, operatorName, action, targetType, targetId, detail, durationMs);
            } catch (Exception e) {
                log.warn("[審計落庫失敗] action={} target={}:{}: {}", action, targetType, targetId, e.getMessage());
            }
        });
    }

    public PageResult<AdminAuditLog> listPage(int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        List<AdminAuditLog> items = auditLogMapper.findPage(safeSize, offset);
        long total = auditLogMapper.countAll();
        return new PageResult<>(items, total, safePage, safeSize);
    }

    @PreDestroy
    public void shutdown() {
        auditExecutor.shutdown();
    }
}
