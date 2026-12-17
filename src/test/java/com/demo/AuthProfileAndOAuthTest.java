package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.UserMapper;
import com.demo.model.AuthResponse;
import com.demo.model.ChangePasswordRequest;
import com.demo.model.OAuthAccount;
import com.demo.model.UpdateProfileRequest;
import com.demo.model.User;
import com.demo.model.UserProfileResponse;
import com.demo.service.AuthService;
import com.demo.service.OAuth2Service;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthProfileAndOAuthTest {

    private UserMapper userMapper;
    private AuthService authService;
    private OAuth2Service oauth2Service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        ObjectMapper mapper = new ObjectMapper();
        authService = new AuthService(userMapper, mapper, "test-auth-secret-2026", 3600);
        oauth2Service = new OAuth2Service(
            authService,
            mapper,
            "test-auth-secret-2026",
            "https://flash-trade-bwz3.onrender.com",
            "google-cid",
            "google-csec",
            "github-cid",
            "github-csec"
        );
    }

    @Test
    void registerWithEmailAndLoginViaEmailWorks() {
        when(userMapper.findByEmail("alice@example.com")).thenReturn(null);
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        when(userMapper.insertUserWithProfile(
            eq("alice"), hashCaptor.capture(), eq("Alice"), eq("USER"), eq("alice@example.com"), isNull(), eq(false)
        )).thenReturn(11L);

        when(userMapper.findById(11L)).thenAnswer(inv -> new User(
            11L, "alice", hashCaptor.getValue(), "Alice", "USER",
            OffsetDateTime.now(), "alice@example.com", null, null, false
        ));

        AuthResponse reg = authService.register("alice", "secret123", "Alice", "Alice@Example.com");
        assertEquals(11L, reg.userId());
        assertEquals("alice@example.com", reg.email());

        when(userMapper.findByUsernameOrEmail("alice@example.com")).thenReturn(new User(
            11L, "alice", hashCaptor.getValue(), "Alice", "USER",
            OffsetDateTime.now(), "alice@example.com", null, null, false
        ));

        AuthResponse login = authService.login("ALICE@example.com", "secret123");
        assertEquals("alice", login.username());
        assertNotNull(login.token());
    }

    @Test
    void updateProfileAndChangePasswordEnforceValidation() {
        User existing = new User(
            20L, "bob", AuthService.OAUTH_ONLY_PASSWORD_MARKER, "Bob", "USER",
            OffsetDateTime.now(), "bob@example.com", null, null, true
        );
        when(userMapper.findById(20L)).thenReturn(existing);
        when(userMapper.findOAuthProvidersByUserId(20L)).thenReturn(List.of("GOOGLE"));
        when(userMapper.findByEmail("bob2@example.com")).thenReturn(null);

        UserProfileResponse initial = authService.getProfile(20L);
        assertFalse(initial.isHasPassword());
        assertEquals(List.of("GOOGLE"), initial.getLinkedProviders());

        // Invalid avatar URL rejected
        UpdateProfileRequest badAvatar = new UpdateProfileRequest();
        badAvatar.setDisplayName("Bob");
        badAvatar.setAvatarUrl("javascript:alert(1)");
        assertThrows(BizException.class, () -> authService.updateProfile(20L, badAvatar));

        // Valid profile update
        UpdateProfileRequest okReq = new UpdateProfileRequest();
        okReq.setDisplayName("Bob Lin");
        okReq.setEmail("bob2@example.com");
        okReq.setAvatarUrl("https://cdn.example.com/bob.png");
        okReq.setBio("Live music fan");
        authService.updateProfile(20L, okReq);
        verify(userMapper).updateProfile(20L, "Bob Lin", "bob2@example.com", "https://cdn.example.com/bob.png", "Live music fan");

        // Partial PATCH omitting email/avatar must preserve existing email
        UpdateProfileRequest partialReq = new UpdateProfileRequest();
        partialReq.setDisplayName("Bob Partial");
        partialReq.setBio("Only bio updated");
        authService.updateProfile(20L, partialReq);
        verify(userMapper).updateProfile(20L, "Bob Partial", "bob@example.com", null, "Only bio updated");

        // OAuth-only user can set initial local password without currentPassword
        ChangePasswordRequest pwdReq = new ChangePasswordRequest();
        pwdReq.setNewPassword("newpass123");
        authService.changePassword(20L, pwdReq);
        verify(userMapper).updatePasswordHash(eq(20L), anyString());
    }

    @Test
    void oauthAutoRegistersAndLinksByEmail() {
        // First time: new user auto-created
        when(userMapper.findOAuthAccount("GOOGLE", "g-100")).thenReturn(null);
        when(userMapper.findByEmail("neo@matrix.io")).thenReturn(null);
        when(userMapper.findByUsername("neo")).thenReturn(null);
        when(userMapper.insertUserWithProfile(
            eq("neo"), eq(AuthService.OAUTH_ONLY_PASSWORD_MARKER), eq("Neo"), eq("USER"),
            eq("neo@matrix.io"), eq("https://img/neo.png"), eq(true)
        )).thenReturn(55L);
        when(userMapper.findById(55L)).thenReturn(new User(
            55L, "neo", AuthService.OAUTH_ONLY_PASSWORD_MARKER, "Neo", "USER",
            OffsetDateTime.now(), "neo@matrix.io", "https://img/neo.png", null, true
        ));

        AuthResponse first = authService.loginOrRegisterOAuth("GOOGLE", "g-100", "neo@matrix.io", "Neo", "https://img/neo.png");
        assertEquals(55L, first.userId());
        verify(userMapper).insertOAuthAccount(55L, "GOOGLE", "g-100", "neo@matrix.io", "https://img/neo.png");

        // Second time: existing OAuth account returns immediately
        OAuthAccount linked = new OAuthAccount();
        linked.setUserId(55L);
        when(userMapper.findOAuthAccount("GOOGLE", "g-100")).thenReturn(linked);

        AuthResponse second = authService.loginOrRegisterOAuth("GOOGLE", "g-100", "neo@matrix.io", "Neo", "https://img/neo.png");
        assertEquals(55L, second.userId());
    }

    @Test
    void oauthStateSignaturePreventsTamperingAndOpenRedirect() {
        String url = oauth2Service.buildAuthorizeUrl("google", "/wallet");
        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(url.contains("client_id=google-cid"));

        String state = oauth2Service.signState("GOOGLE", "/wallet");
        assertEquals("/wallet", oauth2Service.verifyAndExtractRedirect("GOOGLE", state));

        // Provider mismatch rejected
        assertThrows(BizException.class, () -> oauth2Service.verifyAndExtractRedirect("GITHUB", state));

        // Tampered state rejected
        assertThrows(BizException.class, () -> oauth2Service.verifyAndExtractRedirect("GOOGLE", state + "x"));

        // Open redirect sanitized to "/"
        String evilState = oauth2Service.signState("GITHUB", "https://evil.com");
        assertEquals("/", oauth2Service.verifyAndExtractRedirect("GITHUB", evilState));
    }
}
