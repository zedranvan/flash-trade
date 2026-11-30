package com.demo;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper
{
    @Update("UPDATE products SET stock = stock -#{quantity} WHERE id = #{productId} AND stock >= #{quantity}")
    int deductStock(@Param("productId") 				Long productId,
                    @Param("quantity") Integer quantity);
    @Insert("INSERT INTO orders (product_id,quantity) VALUES (#{productId},#{quantity})")
    int insertOrder(@Param("productId") 				Long productId,
                    @Param("quantity") Integer quantity);
}
