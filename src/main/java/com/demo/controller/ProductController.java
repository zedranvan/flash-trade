package com.demo.controller;

import com.demo.mapper.ProductMapper;
import com.demo.model.Product;


import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;

@RestController
public class ProductController
{
    private final ProductMapper productMapper;
    public ProductController(ProductMapper productMapper)
    {
        this.productMapper = productMapper;
    }


    @GetMapping("/products/{id}")
    public Product getProduct(@PathVariable	Long id)
    {
        return productMapper.findById(id);
    }


    @PostMapping("/products")
    public String createProduct(@RequestBody Product product)
    {
        productMapper.insert(product);
        return "created";
    }


    @PutMapping("/products/{id}")
    public String updateStock(
        @PathVariable Long id, 
        @RequestBody Product product
    )
    
    {
        int rows = productMapper.updateStock(id, product.stock());

        return rows > 0 ? "updated" : "not found";
    }


    @DeleteMapping("/products/{id}")
    public String deleProduct(@PathVariable Long id)
    {
        int rows = productMapper.deleteById(id);
        return rows > 0 ? "deleted" : "not found";
    }
}