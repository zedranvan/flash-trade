package com.demo.mapper;

import com.demo.model.OAuthAccount;
import com.demo.model.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface UserMapper {
    User findByUsername(@Param("username") String username);

    User findByEmail(@Param("email") String email);

    User findByUsernameOrEmail(@Param("identifier") String identifier);

    User findById(@Param("id") Long id);

    Long insertUser(
        @Param("username") String username,
        @Param("passwordHash") String passwordHash,
        @Param("displayName") String displayName,
        @Param("role") String role
    );

    Long insertUserWithProfile(
        @Param("username") String username,
        @Param("passwordHash") String passwordHash,
        @Param("displayName") String displayName,
        @Param("role") String role,
        @Param("email") String email,
        @Param("avatarUrl") String avatarUrl,
        @Param("emailVerified") boolean emailVerified
    );

    int updateProfile(
        @Param("id") Long id,
        @Param("displayName") String displayName,
        @Param("email") String email,
        @Param("avatarUrl") String avatarUrl,
        @Param("bio") String bio
    );

    int updatePasswordHash(
        @Param("id") Long id,
        @Param("passwordHash") String passwordHash
    );

    OAuthAccount findOAuthAccount(
        @Param("provider") String provider,
        @Param("providerUserId") String providerUserId
    );

    List<String> findOAuthProvidersByUserId(@Param("userId") Long userId);

    int insertOAuthAccount(
        @Param("userId") Long userId,
        @Param("provider") String provider,
        @Param("providerUserId") String providerUserId,
        @Param("providerEmail") String providerEmail,
        @Param("avatarUrl") String avatarUrl
    );
}
