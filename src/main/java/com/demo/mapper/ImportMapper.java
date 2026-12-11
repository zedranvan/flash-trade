package com.demo.mapper;

import com.demo.model.ImportBatch;
import com.demo.model.ImportRowError;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ImportMapper
{
    Long insertBatch(@Param("fileName") String fileName,
                     @Param("uploaderId") Long uploaderId);

    void finishBatch(
        @Param("id") Long id,
        @Param("totalRows") int totalRows,
        @Param("successRows") int successRows,
        @Param("duplicateRows") int duplicateRows,
        @Param("errorRows") int errorRows,
        @Param("status") String status
    );

    ImportBatch findBatchById(@Param("id") Long id);

    List<ImportBatch> findBatchesPage(
        @Param("limit") int limit,
        @Param("offset") int offset);

    long countBatches();

    Long insertError(
        @Param("batchId") Long batchId,
        @Param("rowNum") int rowNum,
        @Param("externalId") String externalId,
        @Param("rawLine") String rawLine,
        @Param("errorMessage") String errorMessage
    );

    List<ImportRowError> findErrorsByBatch(
        @Param("batchId") Long batchId,
        @Param("status") String status);

    ImportRowError findErrorById(@Param("id") Long id);

    int markErrorResolved(@Param("id") Long id);

    void markBatchRowRecovered(@Param("batchId") Long batchId);
}