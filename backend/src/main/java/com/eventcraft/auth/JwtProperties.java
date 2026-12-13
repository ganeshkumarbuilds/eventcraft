package com.eventcraft.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "eventcraft.security.jwt")
public record JwtProperties(String signingKey, String issuer, String audience, long accessTokenTtlSeconds) {}
