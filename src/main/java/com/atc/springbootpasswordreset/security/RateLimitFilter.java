package com.atc.springbootpasswordreset.security;

import com.atc.springbootpasswordreset.config.RateLimitProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;


public class RateLimitFilter extends OncePerRequestFilter {

	private static final String BODY = "{\"message\":\"Too many requests. Please try again later.\"}";


	private static final long MAX_TRACKED_KEYS = 100_000;

	private final Map<String, RateLimitProperties.Limit> limitsByPath;
	private final Cache<String, Bucket> buckets;

	public RateLimitFilter(RateLimitProperties properties) {
		this.limitsByPath = Map.of(
				"/password/forgot", properties.forgot(),
				"/password/reset", properties.reset(),
				"/auth/login", properties.login());
		Duration longestPeriod = Stream.of(properties.forgot(), properties.reset(), properties.login())
				.map(RateLimitProperties.Limit::period)
				.max(Duration::compareTo)
				.orElseThrow();
		this.buckets = Caffeine.newBuilder()
				.maximumSize(MAX_TRACKED_KEYS)
				.expireAfterAccess(longestPeriod)
				.build();
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !HttpMethod.POST.matches(request.getMethod())
				|| !limitsByPath.containsKey(request.getServletPath());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String path = request.getServletPath();
		RateLimitProperties.Limit limit = limitsByPath.get(path);
		Bucket bucket = buckets.get(path + "|" + request.getRemoteAddr(), key -> newBucket(limit));

		ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
		if (probe.isConsumed()) {
			chain.doFilter(request, response);
			return;
		}

		long retryAfterSeconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1);
		response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
		response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write(BODY);
	}

	// Greedy refill: the bucket refills gradually (capacity tokens spread over the period), so a client
	// that hit the limit can retry after a fraction of the period instead of waiting for all of it.
	private static Bucket newBucket(RateLimitProperties.Limit limit) {
		return Bucket.builder()
				.addLimit(bandwidth -> bandwidth.capacity(limit.capacity())
						.refillGreedy(limit.capacity(), limit.period()))
				.build();
	}
}
