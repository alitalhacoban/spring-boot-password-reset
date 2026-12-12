package com.atc.springbootpasswordreset.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;


@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(
		@DefaultValue("true") boolean enabled,
		@DefaultValue({"10", "15m"}) Limit forgot,
		@DefaultValue({"10", "15m"}) Limit reset,
		@DefaultValue({"10", "5m"}) Limit login) {

	public record Limit(int capacity, Duration period) {
	}
}
