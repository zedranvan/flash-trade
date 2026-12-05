package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.OrderMapper;
import com.demo.model.Order;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
public class OrderService{
	private final OrderMapper orderMapper;

	public OrderService(OrderMapper orderMapper)
	{
		this.orderMapper = orderMapper;
	}
	public Order getOrder(Long id)
	{
		Order order = orderMapper.findById(id);
		if(order == null)
		{
			throw new BizException(404,"訂單不存在");
		}

		return order;
	}


	@Transactional
	public String placeOrder(
		Long productId,
		Integer quantity,
		String idempotenceyKey
	)
	{	
		if(productId == null || quantity == null || quantity <=0)
		{
			throw new BizException(400,"商品ID不能爲空，且購買數量必須大於0");
		}

		if(idempotenceyKey == null || idempotenceyKey.isBlank())
		{
			throw new BizException(400, "缺少冪等鍵 idempotenceyKey");
		}

		int updated = orderMapper.deductStock(productId,quantity);

		if(updated == 0)
		{
			throw new BizException(409,"庫存不足或商品不存在");
		}
	
		
		orderMapper.insertOrder(productId,quantity,idempotenceyKey);
		return "下單成功";
	}

	@Transactional
	public String cancelOrder(Long id)
	{
		Order order = orderMapper.findById(id);
		if(order == null)
		{
			throw new BizException(404, "訂單不存在") ;
		}

		int update =orderMapper.cancelOrder(id);
		if(update == 0)
		{
			throw new BizException(409,"訂單已取消或狀態不允許取消");
		}

		orderMapper.restoreStock(order.productId(),order.quantity());
		return "取消成功，庫存已歸還";
	}

	@Transactional
	public String payOrder(Long id)
	{
		Order order = orderMapper.findById(id);
		if(order == null)
		{
			throw new BizException(404,"訂單不存在");
		}

		int update = orderMapper.payOrder(id);
		if(update == 0)
		{
			throw new BizException(409,"訂單狀態不允許支付");
		}
		return "支付成功";
	}
}