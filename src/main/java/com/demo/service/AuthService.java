package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.UserMapper;
import com.demo.model.AuthResponse;
import com.demo.model.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * 企業級認證服務：PBKDF2 加鹽密碼雜湊 + HS256 JWT 簽發與驗簽
 */
@Service
public class AuthService {
    private static final String JWT_HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
        .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserMapper userMapper;
    private final ObjectMapper objectMapper;
    private final byte[] jwtSecret;
    private final long tokenTtlSeconds;

    public AuthService(
        UserMapper userMapper,
        ObjectMapper objectMapper,
        @Value("${app.auth.secret}") String secret,
        @Value("${app.auth.token-ttl-seconds:86400}") long tokenTtlSeconds
    ) {
        this.userMapper = userMapper;
        this.objectMapper = objectMapper;
        this.jwtSecret = secret.getBytes(StandardCharsets.UTF_8);
        this.tokenTtlSeconds = tokenTtlSeconds;
    }

    public AuthResponse register(String username, String password, String displayName) {
        if (username == null || username.trim().length() < 3 || username.trim().length() > 32) {
            throw new BizException(400, "用戶名長度須為 3~32 個字元");
        }
        if (password == null || password.length() < 6) {
            throw new BizException(400, "密碼長度至少 6 位");
        }
        String cleanUser = username.trim().toLowerCase();
        String name = (displayName == null || displayName.isBlank()) ? cleanUser : displayName.trim();
        String hash = hashPassword(password);

        Long id;
        try {
            id = userMapper.insertUser(cleanUser, hash, name, "USER");
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "用戶名已被註冊");
        }
        User user = userMapper.findById(id);
        return issueResponse(user);
    }

    public AuthResponse login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new BizException(400, "請輸入用戶名與密碼");
        }
        User user = userMapper.findByUsername(username.trim().toLowerCase());
        if (user == null || !verifyPassword(password, user.passwordHash())) {
            throw new BizException(401, "用戶名或密碼錯誤");
        }
        return issueResponse(user);
    }

    public void ensureSeedUser(String username, String password, String displayName, String role) {
        if (userMapper.findByUsername(username) == null) {
            userMapper.insertUser(username, hashPassword(password), displayName, role);
        }
    }

    public AuthUser parseToken(String token) {
        if (token == null || token.isBlank()) {
            throw new BizException(401, "請先登入");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new BizException(401, "無效的登入憑證");
        }
        String signingInput = parts[0] + "." + parts[1];
        String expectedSig = hmacSha256(signingInput);
        if (!MessageDigest.isEqual(
            expectedSig.getBytes(StandardCharsets.UTF_8),
            parts[2].getBytes(StandardCharsets.UTF_8)
        )) {
            throw new BizException(401, "登入憑證簽名驗證失敗");
        }

        try {
            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = objectMapper.readValue(payloadBytes, Map.class);
            long exp = ((Number) claims.get("exp")).longValue();
            if (Instant.now().getEpochSecond() > exp) {
                throw new BizException(401, "登入已過期，請重新登入");
            }
            Long userId = ((Number) claims.get("sub")).longValue();
            String username = String.valueOf(claims.get("username"));
            String displayName = String.valueOf(claims.get("displayName"));
            String role = String.valueOf(claims.get("role"));
            return new AuthUser(userId, username, displayName, role);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(401, "無法解析登入憑證");
        }
    }

    private AuthResponse issueResponse(User user) {
        long exp = Instant.now().getEpochSecond() + tokenTtlSeconds;
        try {
            String payloadJson = objectMapper.writeValueAsString(Map.of(
                "sub", user.id(),
                "username", user.username(),
                "displayName", user.displayName(),
                "role", user.role(),
                "exp", exp
            ));
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
            String signingInput = JWT_HEADER_B64 + "." + payloadB64;
            String token = signingInput + "." + hmacSha256(signingInput);
            return new AuthResponse(token, user.id(), user.username(), user.displayName(), user.role());
        } catch (Exception e) {
            throw new RuntimeException("簽發 JWT 失敗", e);
        }
    }

    private String hmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(jwtSecret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException("HMAC 計算失敗", e);
        }
    }

    private String hashPassword(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = pbkdf2(password, salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
    }

    private boolean verifyPassword(String password, String stored) {
        String[] parts = stored.split(":");
        if (parts.length != 2) {
            return false;
        }
        byte[] salt = Base64.getDecoder().decode(parts[0]);
        byte[] expected = Base64.getDecoder().decode(parts[1]);
        byte[] actual = pbkdf2(password, salt);
        return MessageDigest.isEqual(expected, actual);
    }

    private byte[] pbkdf2(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 65536, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new RuntimeException("密碼雜湊失敗", e);
        }
    }

    public record AuthUser(Long userId, String username, String displayName, String role) {}
}
