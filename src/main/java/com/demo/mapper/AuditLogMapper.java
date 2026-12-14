package com.demo.mapper;

import com.demo.model.AdminAuditLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AuditLogMapper {
    void insertLog(
            @Param("operatorId") Long operatorId,
            @Param("operatorName") String operatorName,
            @Param("action") String action,
            @Param("targetType") String targetType,
            @Param("targetId") String targetId,
            @Param("detail") String detail,
            @Param("durationMs") long durationMs
    );

    List<AdminAuditLog> findPage(@Param("limit") int limit, @Param("offset") int offset);

    long countAll();
}
