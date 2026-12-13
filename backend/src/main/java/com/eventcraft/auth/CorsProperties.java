package com.eventcraft.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "eventcraft.security.cors")
public record CorsProperties(String allowedOrigins) {}
