package com.unand.asrama.security;

import com.unand.asrama.entity.User;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    public static final String CLAIM_TOKEN_TYPE = "tokenType";
    public static final String TOKEN_TYPE_ACCESS = "ACCESS";
    public static final String TOKEN_TYPE_REFRESH = "REFRESH";

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Value("${app.jwt.access-expiration-ms:7200000}")
    private long jwtAccessExpirationMs; // 2 hours

    @Value("${app.jwt.refresh-expiration-ms:604800000}")
    private long jwtRefreshExpirationMs; // 7 days

    @PostConstruct
    public void validateConfiguration() {
        validateJwtSecret();
    }

    private void validateJwtSecret() {
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException(
                    "Konfigurasi JWT_SECRET wajib diisi melalui environment variable dan tidak boleh kosong."
            );
        }
        if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "Konfigurasi JWT_SECRET terlalu pendek; minimal 32 byte diperlukan untuk HMAC-SHA256."
            );
        }
    }

    private SecretKey getSigningKey() {
        validateJwtSecret();
        byte[] keyBytes = jwtSecret.getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateAccessToken(User user) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("id", user.getId());
        claims.put("nim", user.getNim());
        claims.put("nama", user.getNama());
        claims.put("role", user.getRole().name());
        claims.put("deviceId", user.getDeviceId());
        claims.put("pwdVer", computePasswordVersion(user.getPassword()));
        claims.put(CLAIM_TOKEN_TYPE, TOKEN_TYPE_ACCESS);

        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtAccessExpirationMs);

        return Jwts.builder()
                .setClaims(claims)
                .setId(UUID.randomUUID().toString())
                .setSubject(user.getEmail())
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateRefreshToken(User user) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtRefreshExpirationMs);

        return Jwts.builder()
                .setId(UUID.randomUUID().toString())
                .setSubject(user.getEmail())
                .claim("id", user.getId())
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_REFRESH)
                .claim("pwdVer", computePasswordVersion(user.getPassword()))
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String computePasswordVersion(String storedPasswordHash) {
        if (storedPasswordHash == null || storedPasswordHash.isEmpty()) {
            return "";
        }
        return TokenRevocationService.sha256Hex(storedPasswordHash).substring(0, 16);
    }

    public Claims getClaimsFromToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    public String getEmailFromToken(String token) {
        return getClaimsFromToken(token).getSubject();
    }

    public Integer getUserIdFromToken(String token) {
        Object id = getClaimsFromToken(token).get("id");
        if (id instanceof Integer) {
            return (Integer) id;
        } else if (id instanceof Number) {
            return ((Number) id).intValue();
        }
        return null;
    }

    public String getRoleFromToken(String token) {
        Object role = getClaimsFromToken(token).get("role");
        return role != null ? role.toString() : null;
    }

    public String getTokenTypeFromToken(String token) {
        Object tokenType = getClaimsFromToken(token).get(CLAIM_TOKEN_TYPE);
        return tokenType != null ? tokenType.toString() : null;
    }

    public boolean isAccessToken(String token) {
        return TOKEN_TYPE_ACCESS.equals(getTokenTypeFromToken(token));
    }

    public boolean isRefreshToken(String token) {
        return TOKEN_TYPE_REFRESH.equals(getTokenTypeFromToken(token));
    }

    public String getPasswordVersionFromToken(String token) {
        Object pwdVer = getClaimsFromToken(token).get("pwdVer");
        return pwdVer != null ? pwdVer.toString() : null;
    }

    public Long getIssuedAtEpochMs(String token) {
        Date iat = getClaimsFromToken(token).getIssuedAt();
        return iat != null ? iat.getTime() : null;
    }

    public Long getExpirationEpochMs(String token) {
        Date exp = getClaimsFromToken(token).getExpiration();
        return exp != null ? exp.getTime() : null;
    }

    public boolean validateToken(String token) {
        try {
            Jwts.parserBuilder().setSigningKey(getSigningKey()).build().parseClaimsJws(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
}
