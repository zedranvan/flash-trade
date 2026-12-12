package com.demo.model;

public record Category(
    Integer id,
    String code,
    String nameEn,
    String nameZh,
    int sortOrder
) {}
