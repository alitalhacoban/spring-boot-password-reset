package com.atc.springbootpasswordreset;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A throwaway PostgreSQL for integration tests (needs Docker). @ServiceConnection points the
 * datasource at it, and Liquibase creates the schema on startup, so no local database is needed.
 * The container lives as long as the Spring test context, which is cached and shared by every
 * class annotated with {@link IntegrationTest}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer("postgres:17");
	}
}
