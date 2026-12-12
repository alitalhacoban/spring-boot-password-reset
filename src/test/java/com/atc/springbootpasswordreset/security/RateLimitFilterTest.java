package com.atc.springbootpasswordreset.security;

import com.atc.springbootpasswordreset.config.RateLimitProperties;
import com.atc.springbootpasswordreset.config.RateLimitProperties.Limit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure unit test (no Spring context, no database): runs the filter with MockMvc's servlet mocks.
 */
class RateLimitFilterTest {

	private static final Limit TWO_PER_HOUR = new Limit(2, Duration.ofHours(1));

	private RateLimitFilter filter;

	@BeforeEach
	void setUp() {
		filter = new RateLimitFilter(new RateLimitProperties(true, TWO_PER_HOUR, TWO_PER_HOUR, TWO_PER_HOUR));
	}

	@Test
	void requestOverTheLimitGets429WithRetryAfterAndJsonBody() throws Exception {
		assertEquals(200, send("POST", "/password/forgot", "10.0.0.1").getStatus());
		assertEquals(200, send("POST", "/password/forgot", "10.0.0.1").getStatus());

		MockHttpServletResponse rejected = send("POST", "/password/forgot", "10.0.0.1");

		assertEquals(429, rejected.getStatus());
		String retryAfter = rejected.getHeader(HttpHeaders.RETRY_AFTER);
		assertNotNull(retryAfter);
		assertTrue(Long.parseLong(retryAfter) > 0);
		assertEquals("application/json", rejected.getContentType().split(";")[0]);
		assertEquals("{\"message\":\"Too many requests. Please try again later.\"}", rejected.getContentAsString());
	}

	@Test
	void rejectedRequestDoesNotReachTheController() throws Exception {
		send("POST", "/auth/login", "10.0.0.1");
		send("POST", "/auth/login", "10.0.0.1");

		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request("POST", "/auth/login", "10.0.0.1"), new MockHttpServletResponse(), chain);

		assertNull(chain.getRequest(), "the filter chain must not continue");
	}

	@Test
	void eachIpHasItsOwnLimit() throws Exception {
		send("POST", "/password/forgot", "10.0.0.1");
		send("POST", "/password/forgot", "10.0.0.1");

		assertEquals(200, send("POST", "/password/forgot", "10.0.0.2").getStatus());
	}

	@Test
	void eachEndpointHasItsOwnLimit() throws Exception {
		send("POST", "/password/forgot", "10.0.0.1");
		send("POST", "/password/forgot", "10.0.0.1");

		assertEquals(200, send("POST", "/password/reset", "10.0.0.1").getStatus());
		assertEquals(200, send("POST", "/auth/login", "10.0.0.1").getStatus());
	}

	@Test
	void otherMethodsAndPathsAreNotLimited() throws Exception {
		for (int i = 0; i < 5; i++) {
			assertEquals(200, send("GET", "/password/forgot", "10.0.0.1").getStatus());
			assertEquals(200, send("GET", "/me", "10.0.0.1").getStatus());
		}
	}

	private MockHttpServletResponse send(String method, String path, String ip) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request(method, path, ip), response, new MockFilterChain());
		return response;
	}

	private static MockHttpServletRequest request(String method, String path, String ip) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		request.setServletPath(path);
		request.setRemoteAddr(ip);
		return request;
	}
}
