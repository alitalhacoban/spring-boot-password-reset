package com.atc.springbootpasswordreset.config;

import com.atc.springbootpasswordreset.security.AppUserDetailsService;
import com.atc.springbootpasswordreset.security.JsonAccessDeniedHandler;
import com.atc.springbootpasswordreset.security.JsonAuthenticationEntryPoint;
import com.atc.springbootpasswordreset.security.RateLimitFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Stateless JWT security: no session and no cookies. Every request to a protected endpoint must
 * carry "Authorization: Bearer <token>". The password endpoints and login stay public.
 */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfig {

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http,
												   JsonAuthenticationEntryPoint authenticationEntryPoint,
												   JsonAccessDeniedHandler accessDeniedHandler,
												   RateLimitProperties rateLimitProperties) throws Exception {
		if (rateLimitProperties.enabled()) {
			// Runs before token authentication, so a client over the limit is rejected as early as possible.
			http.addFilterBefore(new RateLimitFilter(rateLimitProperties), BearerTokenAuthenticationFilter.class);
		}
		return http
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/password/forgot", "/password/reset", "/auth/login").permitAll()
						.requestMatchers("/error").permitAll()
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth2 -> oauth2
						.jwt(Customizer.withDefaults())
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.build();
	}

	@Bean
	public AuthenticationManager authenticationManager(AppUserDetailsService userDetailsService,
													   PasswordEncoder passwordEncoder) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
		provider.setPasswordEncoder(passwordEncoder);
		return new ProviderManager(provider);
	}
}
