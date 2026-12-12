# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project status

`README.md` is the short user-facing overview; this file holds the design details.

`spring-boot-password-reset` (Maven artifact, `spring.application.name`, default JWT issuer and Compose project name) is a learning project that implements a complete "forgot password" workflow as a REST API: requesting a reset link by email, and resetting the password with the token from that link. Login issues a JWT access token (see Security). There is no frontend or registration; test the API with the Postman collection in `postman/`. New code goes under the `com.atc.springbootpasswordreset` package so that component scanning picks it up.

## Language

The project is English-only: API response messages, validation messages, email texts, code comments, test names/data and the Postman collection. `spring.web.locale=en` with `spring.web.locale-resolver=fixed` keeps responses in English regardless of the client's `Accept-Language` header. Keep new text in English.

## Stack

- Java 21, Spring Boot 4.2.0 (parent POM), Maven via the wrapper (`./mvnw`, Maven 3.10.1).
- Dependencies: `spring-boot-starter-webmvc`, `-validation`, `-mail`, `-data-jpa`, `-liquibase`, `postgresql` driver (runtime), `spring-security-crypto` (BCrypt), `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server`, `spring-boot-docker-compose` (runtime, optional), `bucket4j_jdk17-core` (version in the `bucket4j.version` property; not managed by Boot) + `caffeine` (rate limiting), `lombok` (optional, wired as an annotation processor in `maven-compiler-plugin` and excluded from the boot jar), `spring-boot-starter-webmvc-test`, `spring-boot-testcontainers`, `testcontainers-postgresql`, `testcontainers-junit-jupiter` (test). Spring Boot 4 split the starters by module, so use the module-specific names (`-webmvc`, `-webmvc-test`), not the old `spring-boot-starter-web`.
- `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server` and `spring-boot-starter-security-test` (test) are on the classpath. `config/SecurityConfig` defines the `SecurityFilterChain`; without it Spring Boot's default config would secure every endpoint (HTTP Basic/form login with a generated password).
- Local dependencies come from `compose.yaml`: PostgreSQL 17 on host port 5433 (`password_reset_db`, `postgres`/`postgres`, named volume) and Mailpit (SMTP 1025, UI/API 8025), under the fixed Compose project name `spring-boot-password-reset` (`name:` in `compose.yaml`), so container and volume names do not depend on the checkout folder's name. `docker compose up -d` starts them; `./mvnw spring-boot:run` also starts them through `spring-boot-docker-compose` (disable with `spring.docker.compose.enabled=false`). Port 5433 (not the default 5432) avoids a clash with a locally installed PostgreSQL. Override the database with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
- Schema: Liquibase owns it (`src/main/resources/db/changelog/db.changelog-master.yaml` → `changes/NNN-*.yaml`); `spring.jpa.hibernate.ddl-auto=validate` only checks that the entities match. Schema changes go into a new changeset file with `author: spring-boot-password-reset`; never edit one that has already run (Liquibase identifies a changeset by id + author + file path, so even changing the author makes it run again). `changes/003-seed-demo-user.yaml` runs only in the `dev` context (`spring.liquibase.contexts`, default `dev` via `LIQUIBASE_CONTEXTS`) and inserts `testuser@example.com` / `old-password-123` (BCrypt). `token_hash` is `char(64)`, so the entity field needs `@JdbcTypeCode(SqlTypes.CHAR)` for `validate` to pass.
- Configuration lives in `src/main/resources/application.properties` (`app.password-reset.base-url` / `RESET_BASE_URL`, `app.password-reset.token-ttl` / `RESET_TOKEN_TTL` (default `15m`), `app.password-reset.cooldown` / `RESET_COOLDOWN` (default `60s`), `app.password-reset.max-per-hour` / `RESET_MAX_PER_HOUR` (default `5`), `app.password-reset.cleanup-cron` / `RESET_CLEANUP_CRON` (default `0 0 3 * * *`), `app.rate-limit.*` (see Rate limiting), `app.mail.from` / `MAIL_FROM`, other `MAIL_*` env vars, `app.jwt.secret` / `JWT_SECRET`, `app.jwt.issuer` / `JWT_ISSUER`, `app.jwt.access-token-ttl` / `JWT_ACCESS_TTL` (default `15m`)). The `JWT_SECRET` default is a dev-only value; always override it in production (at least 32 bytes, checked at startup).
- `spring.jpa.open-in-view=false`: lazy associations (e.g. `PasswordResetToken.user`) must be accessed inside a `@Transactional` service method, not in the controller.

## Architecture

Endpoints (`controller/ForgotPasswordController`):

- `POST /password/forgot` `{ email }`: always returns the same 200 message, whether or not the email exists (prevents user enumeration).
- `POST /password/reset` `{ token, newPassword }`: 200 on success; 400 for an invalid token or a validation error.

Flow (`service/PasswordResetService`):

- **Forgot:** locks the user row (`UserRepository.findWithLockByEmail`, `PESSIMISTIC_WRITE`), returns silently if the per-email limit is reached (see Rate limiting), closes the user's still-active tokens, creates a random 32-byte token (`util/ResetTokenUtil`) and stores only its SHA-256 hash in `password_reset_token` (with `createdAt` from the `Clock`). Then it publishes `PasswordResetRequestedEvent`.
- **Reset:** hashes the incoming token and loads it with a row lock (`PasswordResetRepository.findWithLockByTokenHash`), so a token can be used only once even under concurrent requests. It rejects unknown, used (`usedAt` set) and expired tokens with the same `InvalidResetTokenException`, so the client cannot tell them apart. It stores the new password with BCrypt (`config/PasswordEncoderConfig`), sets `usedAt`, closes the user's other active tokens and publishes `PasswordChangedEvent`.
- **Cleanup:** `service/PasswordResetTokenCleanup` (`@Scheduled`, enabled in `config/SchedulingConfig`) deletes tokens that expired more than a day ago (`PasswordResetRepository.deleteExpiredBefore`). Not at expiry: the per-email limit counts tokens created in the last hour, expired ones included.
- **Ordering pitfall:** `invalidateActiveTokens` is a bulk JPQL update with `clearAutomatically = true`, which detaches loaded entities. Make entity changes before calling it; changes made afterwards are silently lost.
- **Entities:** no Lombok `@Data` on entities (`User` uses `@Getter @Setter @ToString(exclude = "password")`): `@Data`'s `toString` would print the password hash, and its `equals`/`hashCode` over mutable fields break entities in hash-based collections.
- **Email normalization:** `util/EmailNormalizer` (trim + `toLowerCase(Locale.ROOT)`; never the default locale, which breaks "I" on Turkish JVMs) is the single rule. The service normalizes before lookup, `User` normalizes on `@PrePersist`/`@PreUpdate`, and `ForgotPasswordRequest.setEmail` trims before `@Email` validation. Provider aliases (Gmail dots, `+tag`) are deliberately not merged. Case-insensitive uniqueness comes from the `users_email_lower_uq` index on `lower(email)` (Liquibase changeset `001`).
- **Password limits:** BCrypt accepts at most 72 bytes. `@Size(max = 64)` on the DTO counts characters, so the service also checks the UTF-8 byte length and throws `InvalidPasswordException`.

Security (`config/SecurityConfig`, `config/JwtConfig`, `security/`):

- Stateless: CSRF off, no session. Public: `POST /password/forgot`, `POST /password/reset`, `POST /auth/login` and `/error` (must stay public, otherwise Spring's 400/415 error responses become 401). Everything else needs `Authorization: Bearer <token>`.
- `POST /auth/login` `{ email, password }` (`controller/AuthController` → `service/AuthService`): authenticates through `AuthenticationManager` (`DaoAuthenticationProvider` + `security/AppUserDetailsService`, which normalizes the email with `EmailNormalizer`, + the BCrypt `PasswordEncoder`) and returns `{ accessToken, tokenType: "Bearer", expiresIn }`. Unknown email, wrong password and passwords over 72 bytes all get the same 401 `{"message":"Invalid email or password."}` (handled in `GlobalExceptionHandler`).
- Tokens are HS256 JWTs signed with `app.jwt.secret`; claims `iss`, `sub` (user id), `email`, `iat`, `exp` (from the `Clock` bean). The encoder needs an explicit `JwsHeader.with(MacAlgorithm.HS256)`, otherwise it looks for an RSA key. `JwtDecoder` checks signature, `exp`/`nbf` (with the app `Clock`) and issuer.
- `GET /me` (`controller/MeController`) returns `{ id, email }` from the token claims; a simple protected endpoint.
- 401/403 from the filter chain never reach `GlobalExceptionHandler`; `security/JsonAuthenticationEntryPoint` and `JsonAccessDeniedHandler` write `{"message": ...}` and keep the `WWW-Authenticate: Bearer` header.

Rate limiting (two layers):

- **Per email** (`PasswordResetService.isRateLimited`, DB-backed): `POST /password/forgot` creates no token and sends no email if the user got a token within `app.password-reset.cooldown` (60s) or already has `max-per-hour` (5) tokens from the last hour. It runs under the user row lock and before `invalidateActiveTokens`, so the user's existing link keeps working. The response is the same 200, so the limit reveals nothing. Uses `PasswordResetRepository.findLatestCreatedAt` / `countByUserIdAndCreatedAtAfter` (index `password_reset_token_user_created_idx`).
- **Per IP** (`security/RateLimitFilter`, Bucket4j token bucket per endpoint + `request.getRemoteAddr()`, buckets in a bounded, expiring Caffeine cache): `POST` on `/password/forgot`, `/password/reset` and `/auth/login`; limits from `config/RateLimitProperties` (`app.rate-limit.{forgot,reset,login}.capacity|period`, `app.rate-limit.enabled`). Over the limit: 429, `Retry-After` (seconds) and `{"message":"Too many requests. Please try again later."}`. The filter is not a `@Component` (Boot would also register it as a servlet filter); `SecurityConfig` adds it before `BearerTokenAuthenticationFilter`.

Emails (`event/PasswordResetEmailListener` → `service/EmailService`): listeners are `@Async` + `@TransactionalEventListener(AFTER_COMMIT)`, so an email is sent only after the transaction commits and never blocks the request. Send failures are logged, not rethrown. The service publishes through `event/AfterCommitEventPublisher`, whose `publish` is `@Transactional(propagation = MANDATORY)`: an AFTER_COMMIT listener silently drops events published outside a transaction, so this makes a missing transaction (or a self-invocation that bypasses the proxy) fail with `IllegalTransactionStateException` instead. Do not call `ApplicationEventPublisher` directly for these events.

Errors (`exception/GlobalExceptionHandler`): returns `{ "message": ..., "errors": { field: message } }` with status 400 for validation errors and the app's own exceptions. Malformed JSON, wrong Content-Type and wrong HTTP method are left to Spring's defaults (400/415/405).

Time comes from an injectable `Clock` bean (`config/ClockConfig`, UTC).

Known limitations: access tokens cannot be revoked: a token issued before a password reset stays valid until it expires. There is no refresh token. The per-IP limit is in memory, so it is per application instance and resets on restart (several instances would need a shared store such as `bucket4j-redis`); behind a reverse proxy, `server.forward-headers-strategy` must be set or every client shares the proxy's IP. There is no per-account login lockout (only the per-IP limit). The reset link in the email points to a page that does not exist (API only).

## Testing

`ForgotPasswordRequestTest` (plain Bean Validation), `EmailNormalizerTest` and `security/RateLimitFilterTest` (runs the filter with servlet mocks) are pure unit tests that need neither a database nor Docker.

Every integration test uses `@IntegrationTest` (in the test root package) instead of a bare `@SpringBootTest`: it adds `TestcontainersConfiguration` (a `postgres:17` container wired in with `@ServiceConnection`; needs Docker running) and the `test` profile (`src/test/resources/application-test.properties`: Liquibase context `test`, so no demo user, and very high per-IP limits so tests never get 429). Liquibase builds the schema in the container, so no local database or hand-made SQL is needed. Classes with the same configuration share one cached context and container. Tests insert users with `insert ... returning id` via `JdbcTemplate`.

`controller/AuthControllerTest` is an `@IntegrationTest` + `@AutoConfigureMockMvc` + `@Transactional` test for login, `/me` (missing, tampered and expired tokens) and that the public endpoints stay public. It inserts a user with a BCrypt password via `JdbcTemplate`; MockMvc runs in the test thread, so it sees the uncommitted row.

`event/AfterCommitEmailTest` is an `@IntegrationTest` that is deliberately not `@Transactional` (a rolled-back test transaction never fires AFTER_COMMIT). It commits real rows, deletes them in `@AfterEach`, and checks that the email is sent after commit, not sent on rollback, and that publishing outside a transaction throws. The listener is `@Async`, so it verifies with Mockito `timeout()`/`after()`.

`service/PasswordResetServiceTest` is an `@IntegrationTest` + `@Transactional` test (rolled back after each test). `EmailService` is replaced with `@MockitoBean`. Reset tests create tokens by hand (with `createdAt`) so they know the raw token. Tests that request several tokens for one user must get past the per-email cooldown: `backdateTokens(Duration)` moves the user's `created_at` values into the past.

## Commands

```bash
docker compose up -d                 # start PostgreSQL (5433) and Mailpit (1025/8025)
./mvnw clean package                 # build + run tests (needs Docker for Testcontainers)
./mvnw test                          # run all tests
./mvnw test -Dtest=ClassName         # single test class
./mvnw test -Dtest=ClassName#method  # single test method
./mvnw test -Dtest='ForgotPasswordRequestTest,EmailNormalizerTest,RateLimitFilterTest'  # no DB/Docker needed
./mvnw spring-boot:run               # run the app (default port 8080); also starts compose.yaml
./mvnw -DskipTests package           # build jar without tests
```

There is no linter or formatter configured. Indentation is mixed (tabs in some files, 4 spaces in others); follow the style of the file you are editing and use tabs in new files.
