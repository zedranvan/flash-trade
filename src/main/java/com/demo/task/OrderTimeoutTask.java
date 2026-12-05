package com.demo.task;

import com.demo.mapper.OrderMapper;
import com.demo.service.OrderService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderTimeoutTask
{
    private final OrderMapper orderMapper;
    private final OrderService orderService;
      private static final Logger log =
    LoggerFactory.getLogger(OrderTimeoutTask.class);

    public OrderTimeoutTask(
        OrderMapper orderMapper,
        OrderService orderService
    )
    {
        this.orderMapper = orderMapper;
        this.orderService = orderService;
    }

    @Scheduled(fixedDelay = 10000)
    public void closeExpiredOrders()
    {
        List<Long> expiredIds = orderMapper.findExpiredOrderIds();
        for(Long id : expiredIds)
        {
            try
            {
                orderService.cancelOrder(id);
                  log.info("[定时关单] 已自动取消超时订单 id={}", id
                );
            }
            catch(Exception e)
            {
                //单笔失败（比如刚好被用户支付了）记个日志跳过，不影响后面其他订单
                log.warn("[定时关单] 跳过订单 id={}, 原因: {}", id, e.getMessage());
            }
        }
    }
}