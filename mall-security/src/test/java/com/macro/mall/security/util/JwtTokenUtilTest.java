package com.macro.mall.security.util;

import cn.hutool.jwt.JWTUtil;
import cn.hutool.jwt.signers.JWTSignerUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenUtilTest {

    private static final String SECRET = "test-secret-for-jwt-token-util";

    private JwtTokenUtil jwtTokenUtil;
    private UserDetails admin;

    @BeforeEach
    void setUp() throws Exception {
        jwtTokenUtil = new JwtTokenUtil();
        setField("secret", SECRET);
        setField("expiration", 3600L);
        setField("tokenHead", "Bearer ");
        admin = User.withUsername("admin").password("password").authorities("ROLE_ADMIN").build();
    }

    private void setField(String name, Object value) throws Exception {
        Field field = JwtTokenUtil.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(jwtTokenUtil, value);
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void generatedTokenStillValidates() {
        String token = jwtTokenUtil.generateToken(admin);
        assertEquals("admin", jwtTokenUtil.getUserNameFromToken(token));
        assertTrue(jwtTokenUtil.validateToken(token, admin));
    }

    @Test
    void algNoneTokenIsRejected() {
        // Forged token: no signature, no exp, claims to be admin.
        String forged = base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}")
                + "." + base64Url("{\"sub\":\"admin\"}") + ".";
        assertNull(jwtTokenUtil.getUserNameFromToken(forged));
        assertFalse(jwtTokenUtil.validateToken(forged, admin));
    }

    @Test
    void tokenSignedWithAnotherAlgorithmIsRejected() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "admin");
        claims.put("exp", System.currentTimeMillis() + 60_000);
        String hs512 = JWTUtil.createToken(claims,
                JWTSignerUtil.hs512(SECRET.getBytes(StandardCharsets.UTF_8)));
        assertNull(jwtTokenUtil.getUserNameFromToken(hs512));
        assertFalse(jwtTokenUtil.validateToken(hs512, admin));
    }

    @Test
    void tokenWithoutExpirationIsRejected() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "admin");
        String noExp = JWTUtil.createToken(claims, SECRET.getBytes(StandardCharsets.UTF_8));
        assertFalse(jwtTokenUtil.validateToken(noExp, admin));
    }
}
