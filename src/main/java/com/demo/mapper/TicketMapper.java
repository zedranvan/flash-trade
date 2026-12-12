package com.demo.mapper;

import com.demo.model.Ticket;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TicketMapper {
    void insertTicket(
        @Param("orderId") Long orderId,
        @Param("userId") Long userId,
        @Param("tierId") Long tierId,
        @Param("ticketCode") String ticketCode
    );

    List<Ticket> findByOrderId(@Param("orderId") Long orderId);

    List<Ticket> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    int voidUnusedTicketsByOrder(@Param("orderId") Long orderId);

    List<Ticket> findByUserId(@Param("userId") Long userId);

    Ticket findByCode(@Param("ticketCode") String ticketCode);

    int verifyTicket(@Param("ticketCode") String ticketCode, @Param("gateId") String gateId);
}
