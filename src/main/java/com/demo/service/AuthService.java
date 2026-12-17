package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.UserMapper;
import com.demo.model.AuthResponse;
import com.demo.model.ChangePasswordRequest;
import com.demo.model.OAuthAccount;
import com.demo.model.UpdateProfileRequest;
import com.demo.model.User;
import com.demo.model.UserProfileResponse;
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 企業級認證服務：PBKDF2 加鹽密碼雜湊 + HS256 JWT + 郵箱/用戶名雙軌登入 + OAuth 2.0 自動註冊綁定 + 個人中心管理
 */
@Service
public class AuthService {
    public static final String OAUTH_ONLY_PASSWORD_MARKER = "!OAUTH_ONLY!";
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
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
        return register(username, password, displayName, null);
    }

    public AuthResponse register(String username, String password, String displayName, String email) {
        if (username == null || username.trim().length() < 3 || username.trim().length() > 32) {
            throw new BizException(400, "用戶名長度須為 3~32 個字元");
        }
        if (password == null || password.length() < 6) {
            throw new BizException(400, "密碼長度至少 6 位");
        }
        String cleanUser = username.trim().toLowerCase(Locale.ROOT);
        String name = (displayName == null || displayName.isBlank()) ? cleanUser : displayName.trim();
        String cleanEmail = normalizeOptionalEmail(email);
        if (cleanEmail != null && userMapper.findByEmail(cleanEmail) != null) {
            throw new BizException(409, "此電子郵箱已被註冊");
        }
        String hash = hashPassword(password);

        Long id;
        try {
            if (cleanEmail != null) {
                id = userMapper.insertUserWithProfile(cleanUser, hash, name, "USER", cleanEmail, null, false);
            } else {
                id = userMapper.insertUser(cleanUser, hash, name, "USER");
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "用戶名或電子郵箱已被註冊");
        }
        User user = userMapper.findById(id);
        return issueResponse(user);
    }

    public AuthResponse login(String identifier, String password) {
        if (identifier == null || identifier.isBlank() || password == null || password.isBlank()) {
            throw new BizException(400, "請輸入用戶名/郵箱與密碼");
        }
        String normalized = identifier.trim().toLowerCase(Locale.ROOT);
        User user = userMapper.findByUsernameOrEmail(normalized);
        if (user == null) {
            user = userMapper.findByUsername(normalized);
        }
        if (user == null || OAUTH_ONLY_PASSWORD_MARKER.equals(user.passwordHash())
            || !verifyPassword(password, user.passwordHash())) {
            throw new BizException(401, "帳號或密碼錯誤");
        }
        return issueResponse(user);
    }

    public UserProfileResponse getProfile(Long userId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new BizException(404, "用戶不存在");
        }
        return toProfileResponse(user);
    }

    public UserProfileResponse updateProfile(Long userId, UpdateProfileRequest req) {
        User existing = userMapper.findById(userId);
        if (existing == null) {
            throw new BizException(404, "用戶不存在");
        }
        String displayName = (req.getDisplayName() == null || req.getDisplayName().isBlank())
            ? existing.displayName()
            : req.getDisplayName().trim();
        if (displayName.length() > 60) {
            throw new BizException(400, "顯示名稱不可超過 60 個字元");
        }

        String cleanEmail = (req.getEmail() == null)
            ? existing.email()
            : normalizeOptionalEmail(req.getEmail());
        if (cleanEmail != null) {
            User conflict = userMapper.findByEmail(cleanEmail);
            if (conflict != null && !conflict.id().equals(userId)) {
                throw new BizException(409, "此電子郵箱已被其他帳號使用");
            }
        }

        String avatarUrl = (req.getAvatarUrl() == null)
            ? existing.avatarUrl()
            : (req.getAvatarUrl().isBlank() ? null : req.getAvatarUrl().trim());
        if (avatarUrl != null && !avatarUrl.startsWith("http://") && !avatarUrl.startsWith("https://")) {
            throw new BizException(400, "頭像網址須為 http:// 或 https:// 開頭");
        }
        if (avatarUrl != null && avatarUrl.length() > 500) {
            throw new BizException(400, "頭像網址過長");
        }

        String bio = (req.getBio() == null)
            ? existing.bio()
            : (req.getBio().isBlank() ? null : req.getBio().trim());
        if (bio != null && bio.length() > 300) {
            throw new BizException(400, "個人簡介不可超過 300 個字元");
        }

        try {
            userMapper.updateProfile(userId, displayName, cleanEmail, avatarUrl, bio);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "此電子郵箱已被其他帳號使用");
        }
        return toProfileResponse(userMapper.findById(userId));
    }

    public void changePassword(Long userId, ChangePasswordRequest req) {
        if (req == null || req.getNewPassword() == null || req.getNewPassword().length() < 6) {
            throw new BizException(400, "新密碼長度至少 6 位");
        }
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new BizException(404, "用戶不存在");
        }
        boolean hasExistingPassword = user.passwordHash() != null
            && !OAUTH_ONLY_PASSWORD_MARKER.equals(user.passwordHash());
        if (hasExistingPassword) {
            if (req.getCurrentPassword() == null || !verifyPassword(req.getCurrentPassword(), user.passwordHash())) {
                throw new BizException(400, "目前密碼不正確");
            }
        }
        userMapper.updatePasswordHash(userId, hashPassword(req.getNewPassword()));
    }

    /**
     * 第三方 OAuth 2.0（Google / GitHub）登入：已綁定直接登入；同郵箱自動綁定；全新用戶自動建帳
     */
    public AuthResponse loginOrRegisterOAuth(
        String provider,
        String providerUserId,
        String email,
        String displayName,
        String avatarUrl
    ) {
        String cleanProvider = provider.trim().toUpperCase(Locale.ROOT);
        String cleanEmail = normalizeOptionalEmail(email);
        String cleanAvatar = (avatarUrl == null || avatarUrl.isBlank()) ? null : avatarUrl.trim();

        OAuthAccount linked = userMapper.findOAuthAccount(cleanProvider, providerUserId);
        if (linked != null) {
            User existing = userMapper.findById(linked.getUserId());
            if (existing != null) {
                return issueResponse(existing);
            }
        }

        User targetUser = null;
        if (cleanEmail != null) {
            targetUser = userMapper.findByEmail(cleanEmail);
        }

        if (targetUser == null) {
            String generatedUsername = generateUniqueUsername(cleanProvider, cleanEmail, displayName);
            String finalDisplay = (displayName == null || displayName.isBlank())
                ? generatedUsername
                : displayName.trim();
            Long newId = userMapper.insertUserWithProfile(
                generatedUsername,
                OAUTH_ONLY_PASSWORD_MARKER,
                finalDisplay,
                "USER",
                cleanEmail,
                cleanAvatar,
                cleanEmail != null
            );
            targetUser = userMapper.findById(newId);
        }

        userMapper.insertOAuthAccount(
            targetUser.id(),
            cleanProvider,
            providerUserId,
            cleanEmail,
            cleanAvatar
        );
        return issueResponse(targetUser);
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

    private UserProfileResponse toProfileResponse(User user) {
        List<String> providers = userMapper.findOAuthProvidersByUserId(user.id());
        UserProfileResponse resp = new UserProfileResponse();
        resp.setUserId(user.id());
        resp.setUsername(user.username());
        resp.setDisplayName(user.displayName());
        resp.setEmail(user.email());
        resp.setAvatarUrl(user.avatarUrl());
        resp.setBio(user.bio());
        resp.setRole(user.role());
        resp.setEmailVerified(Boolean.TRUE.equals(user.emailVerified()));
        resp.setHasPassword(user.passwordHash() != null && !OAUTH_ONLY_PASSWORD_MARKER.equals(user.passwordHash()));
        resp.setLinkedProviders(providers == null ? Collections.emptyList() : providers);
        resp.setCreatedAt(user.createdAt());
        return resp;
    }

    private String generateUniqueUsername(String provider, String email, String displayName) {
        String base = null;
        if (email != null && email.contains("@")) {
            base = email.substring(0, email.indexOf('@'));
        } else if (displayName != null && !displayName.isBlank()) {
            base = displayName;
        } else {
            base = provider.toLowerCase(Locale.ROOT) + "_user";
        }
        String sanitized = base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        if (sanitized.length() < 3) {
            sanitized = provider.toLowerCase(Locale.ROOT) + "_u";
        }
        if (sanitized.length() > 22) {
            sanitized = sanitized.substring(0, 22);
        }
        if (userMapper.findByUsername(sanitized) == null) {
            return sanitized;
        }
        for (int i = 0; i < 8; i++) {
            String candidate = sanitized + "_" + (1000 + RANDOM.nextInt(9000));
            if (userMapper.findByUsername(candidate) == null) {
                return candidate;
            }
        }
        return sanitized + "_" + (Instant.now().getEpochSecond() % 100000);
    }

    private String normalizeOptionalEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return null;
        }
        String cleaned = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (cleaned.length() > 160 || !EMAIL_PATTERN.matcher(cleaned).matches()) {
            throw new BizException(400, "電子郵箱格式不正確");
        }
        return cleaned;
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
            return new AuthResponse(
                token,
                user.id(),
                user.username(),
                user.displayName(),
                user.role(),
                user.email(),
                user.avatarUrl()
            );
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
        if (stored == null || !stored.contains(":")) {
            return false;
        }
        String[] parts = stored.split(":", 2);
        byte[] salt = Base64.getDecoder().decode(parts[0]);
        byte[] expected = Base64.getDecoder().decode(parts[1]);
        byte[] actual = pbkdf2(password, salt);
        return MessageDigest.isEqual(expected, actual);
    }

    private byte[] pbkdf2(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 65536, 256);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new RuntimeException("密碼雜湊失敗", e);
        }
    }

    public record AuthUser(Long userId, String username, String displayName, String role) {}
}
