package com.demo;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
public class OrderService{
	private final OrderMapper orderMapper;

	public OrderService(OrderMapper orderMapper)
	{
		this.orderMapper = orderMapper;
	}

	@Transactional
	public String placeOrder(Long productId,Integer quantity){
		int updated = orderMapper.deductStock(productId,quantity);

		if(updated == 0){
			return "庫存不足或商品不存在";
		}
		int boom = 1/0; //模擬庫存剛剛扣完，程序來不及寫訂單，崩潰
		
		orderMapper.insertOrder(productId,quantity);
		return "下單成功";
	}
}