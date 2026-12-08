package com.demo.mapper;

import com.demo.model.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper {
    User findByUsername(@Param("username") String username);

    User findById(@Param("id") Long id);

    Long insertUser(
        @Param("username") String username,
        @Param("passwordHash") String passwordHash,
        @Param("displayName") String displayName,
        @Param("role") String role
    );
}
