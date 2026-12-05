package com.demo.mapper;

import com.demo.model.Product;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
@Mapper
public interface ProductMapper
{
    @Select("SELECT id, name, stock FROM products WHERE id = #{id}")
    Product findById(Long id);

    @Insert("INSERT INTO products (name,stock) VALUES(#{name},#{stock})")
    int insert(Product product);

    @Update("UPDATE products SET stock =#{stock} WHERE id = #{id}")
    int updateStock(@Param("id") Long id, @Param("stock") Integer stock);

    @Delete("DELETE FROM products WHERE id = #{id}")
    int deleteById(Long id);		


}