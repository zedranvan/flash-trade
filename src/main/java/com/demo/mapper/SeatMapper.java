package com.demo.mapper;

import com.demo.model.EventSeat;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface SeatMapper {
    List<EventSeat> findByEventId(@Param("eventId") Long eventId);

    List<EventSeat> findByIdsForUpdate(@Param("seatIds") List<Long> seatIds);

    int lockSeatsForOrder(
        @Param("seatIds") List<Long> seatIds,
        @Param("orderId") Long orderId,
        @Param("userId") Long userId
    );

    int markSeatsSoldForOrder(@Param("orderId") Long orderId);

    int releaseSeatsForOrder(@Param("orderId") Long orderId);
}
