package com.demo.model;

public record AuthRequest(
    String username,
    String password,
    String displayName
) {}
