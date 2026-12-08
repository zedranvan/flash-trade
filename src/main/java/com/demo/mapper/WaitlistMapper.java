package com.demo.mapper;

import com.demo.model.WaitingQueueEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface WaitlistMapper {
    Long insertEntry(
        @Param("tierId") Long tierId,
        @Param("userId") Long userId,
        @Param("quantity") Integer quantity
    );

    WaitingQueueEntry findById(@Param("id") Long id);

    List<WaitingQueueEntry> findByUserId(@Param("userId") Long userId);

    WaitingQueueEntry findWaitingByUserAndTier(@Param("userId") Long userId, @Param("tierId") Long tierId);

    WaitingQueueEntry lockNextEligible(@Param("tierId") Long tierId, @Param("availableStock") Integer availableStock);

    int markAllocated(@Param("id") Long id, @Param("orderId") Long orderId);

    int cancelEntry(@Param("id") Long id, @Param("userId") Long userId);
}
