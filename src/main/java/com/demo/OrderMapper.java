package com.demo;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
public interface OrderMapper
{
    @Update("UPDATE products SET stock = stock -#{quantity} WHERE id = #{productId} AND stock >= #{quantity}")
    int deductStock(@Param("productId")                 Long productId,
                    @Param("quantity") Integer quantity);


    @Insert("INSERT INTO orders (product_id,quantity,idempotency_key) VALUES (#{productId},#{quantity},#{idempotency_key})")
    int insertOrder(@Param("productId")                 Long productId,
                    @Param("quantity") Integer quantity,
                    @Param("idempotency_key")String idempotencyKey);


    @Select("SELECT id,product_id,quantity,status,created_at,idempotency_key FROM orders WHERE id =#{id}")
    Order findById(Long id);


    @Update("UPDATE orders SET status = 'CANCELLED' WHERE id = #{id} AND status = 'CREATED'")
    int cancelOrder(Long id);


    @Update("UPDATE products SET stock = stock + #{quantity} WHERE id = #{productId}")
    int restoreStock(@Param("productId")                  Long productId,
                     @Param("quantity") Integer quantity);


    @Update("UPDATE orders SET status = 'PAID' WHERE id =#{id} AND status = 'CREATED'")
    int payOrder(Long id);


    @Select("SELECT id FROM orders WHERE status = 'CREATED' AND created_at < NOW() - INTERVAL '1 minute' LIMIT 50")
    List<Long> findExpiredOrderIds();
}
