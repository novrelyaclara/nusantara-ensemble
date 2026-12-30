package com.nusantara.ensemble;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties("ensemble")
public record EnsembleProperties(List<String> allowedOrigins, long silenceMs, int roomsPerMinute) {
}
