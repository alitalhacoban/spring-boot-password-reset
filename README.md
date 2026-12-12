# Spring Boot Password Reset

![Java 21](https://img.shields.io/badge/Java-21-blue)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.2-brightgreen)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-336791)
![License: MIT](https://img.shields.io/badge/License-MIT-yellow)

A complete, production-style **"forgot password" flow** for a Spring Boot REST API, built as a
learning project. You ask for a reset link by email, the link carries a single-use token that
expires, and the token lets you set a new password. JWT login and a protected endpoint are
included, so you can see the whole cycle from start to finish: the old password stops working
and the new one logs you in.

There is no frontend. You drive the API with `curl` or the Postman collection in [`postman/`](postman),
and read the emails in a local Mailpit inbox.

## What you can learn from it

- **No user enumeration:** `/password/forgot` returns the same response whether the email exists or not.
- **Safe reset tokens:** 32 random bytes from `SecureRandom`. Only a SHA-256 hash goes into the
  database. Tokens expire after 15 minutes and can be used once.
- **Concurrency-safe single use:** the token row is locked (`PESSIMISTIC_WRITE`), so two parallel
  requests cannot both use the same token.
- **Old links stop working:** requesting a new link, or resetting the password, closes the
  user's other active tokens.
- **Emails after commit:** emails go out from an `@Async` `@TransactionalEventListener(AFTER_COMMIT)`.
  A rolled-back request sends nothing, and a slow SMTP server never blocks the API.
- **BCrypt pitfalls:** BCrypt ignores everything after 72 *bytes*. A 64-character limit is not
  enough on its own, because non-ASCII characters take several bytes, so the byte length is checked too.
- **Rate limiting in two layers:** per email (DB-backed: one email per minute, five per hour, same
  response so nothing leaks) and per IP (Bucket4j token bucket, `429` + `Retry-After`).
- **Stateless JWT login** with Spring Security's OAuth2 resource server (HS256), with JSON 401/403 responses.
- **Email normalization** with `Locale.ROOT` (the default locale breaks `I` → `i` on Turkish JVMs)
  and a unique index on `lower(email)`.
- **Liquibase** schema migrations and **Testcontainers** integration tests against a real PostgreSQL.

## How the flow works

```mermaid
sequenceDiagram
    actor U as User
    participant API as Spring Boot API
    participant DB as PostgreSQL
    participant M as Mail (Mailpit)

    U->>API: POST /password/forgot { email }
    API->>DB: lock user row, close active tokens
    API->>DB: store SHA-256(token), expires in 15 min
    API-->>U: 200 "If this email address is registered, ..."
    Note over API,M: after the transaction commits (async)
    API->>M: email with link ?token=<raw token>

    U->>API: POST /password/reset { token, newPassword }
    API->>DB: find token by hash (row lock)
    alt unknown, used or expired
        API-->>U: 400 (same error for all three)
    else valid
        API->>DB: save BCrypt(newPassword), mark token used, close other tokens
        API-->>U: 200 "Your password has been updated."
        API->>M: "your password was changed" notification
    end
```

## Quick start

Requirements: **Java 21** and **Docker**.

```bash
git clone https://github.com/<your-username>/spring-boot-password-reset.git
cd spring-boot-password-reset
./mvnw spring-boot:run
```

`spring-boot:run` also starts the services in `compose.yaml` (PostgreSQL on port 5433 and Mailpit)
and stops them on exit. Liquibase creates the schema and a demo user.

| What | Where |
|------|-------|
| API | http://localhost:8080 |
| Mailpit inbox (emails sent by the app) | http://localhost:8025 |
| Demo user | `testuser@example.com` / `old-password-123` |

## Try it

```bash
# 1. Request a reset link
curl -X POST localhost:8080/password/forgot -H 'Content-Type: application/json' \
     -d '{"email":"testuser@example.com"}'

# 2. Open http://localhost:8025, copy the token from the link in the email, then:
curl -X POST localhost:8080/password/reset -H 'Content-Type: application/json' \
     -d '{"token":"<token>","newPassword":"new-password-123"}'

# 3. Log in with the new password
curl -X POST localhost:8080/auth/login -H 'Content-Type: application/json' \
     -d '{"email":"testuser@example.com","password":"new-password-123"}'

# 4. Call a protected endpoint with the returned accessToken
curl localhost:8080/me -H 'Authorization: Bearer <accessToken>'
```

### Postman

Import [`postman/spring-boot-password-reset.postman_collection.json`](postman/spring-boot-password-reset.postman_collection.json)
and run it against the running app. It has four folders: the end-to-end flow (it reads the reset
email from Mailpit through its API and extracts the token), security checks, validation errors, and
JWT authentication.

## Endpoints

| Method | Path | Body | Auth | Responses |
|--------|------|------|------|-----------|
| POST | `/password/forgot` | `{ "email" }` | public | 200 (always the same message), 400, 429 |
| POST | `/password/reset` | `{ "token", "newPassword" }` | public | 200, 400 (invalid token or validation), 429 |
| POST | `/auth/login` | `{ "email", "password" }` | public | 200 `{ accessToken, tokenType, expiresIn }`, 401, 429 |
| GET | `/me` | – | Bearer | 200 `{ id, email }`, 401 |

Errors are JSON: `{ "message": "...", "errors": { "field": "..." } }` (`errors` only for validation).
New passwords must be 8–64 characters and at most 72 bytes in UTF-8.

## Project structure

```
src/main/java/com/atc/springbootpasswordreset
├── config/       Security filter chain, JWT encoder/decoder, BCrypt, Clock, async, scheduling
├── controller/   ForgotPasswordController, AuthController, MeController
├── service/      PasswordResetService (the core flow), AuthService, EmailService, token cleanup job
├── event/        After-commit events and the email listener
├── security/     Rate limit filter, JSON 401/403 handlers, UserDetailsService
├── domain/       Entities (User, PasswordResetToken) and request/response DTOs
├── repository/   Spring Data JPA repositories (with row-lock queries)
├── exception/    GlobalExceptionHandler and app exceptions
└── util/         ResetTokenUtil (token + SHA-256), EmailNormalizer
src/main/resources/db/changelog   Liquibase migrations
```

A good place to start reading is `service/PasswordResetService`.

## Tech stack

Java 21 · Spring Boot 4 (Web MVC, Data JPA, Validation, Mail, Security, OAuth2 Resource Server) ·
PostgreSQL 17 · Liquibase · Bucket4j + Caffeine · Lombok · JUnit 5, Mockito, Testcontainers ·
Docker Compose · Mailpit

## Tests

```bash
./mvnw test   # needs Docker: Testcontainers starts a throwaway PostgreSQL
./mvnw test -Dtest='ForgotPasswordRequestTest,EmailNormalizerTest,RateLimitFilterTest'   # no Docker needed
```

The integration tests cover token expiry and reuse, closing older tokens, the per-email limits,
email normalization (including the Turkish `I` case), login and JWT validation (missing, tampered and expired tokens), and that the
email is sent only after commit and never after a rollback.

## Configuration

Defaults are meant for local development and can be overridden with environment variables:

| Variable | Default | Purpose |
|----------|---------|---------|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5433/password_reset_db`, `postgres`, `postgres` | Database |
| `RESET_BASE_URL` | `http://localhost:8080/reset-password` | Link in the reset email |
| `RESET_TOKEN_TTL` | `15m` | Reset token lifetime |
| `RESET_COOLDOWN`, `RESET_MAX_PER_HOUR` | `60s`, `5` | Per-email limits |
| `JWT_SECRET` | dev-only value | HS256 key, at least 32 bytes. **Always override it outside local development.** |
| `JWT_ACCESS_TTL` | `15m` | Access token lifetime |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_FROM` | `localhost`, `1025`, `no-reply@spring-boot-password-reset.local` | SMTP |

The full list is in [`application.properties`](src/main/resources/application.properties).

## Known limitations

These are deliberate, to keep the project focused:

- Access tokens cannot be revoked; a token issued before a password reset stays valid until it expires. There is no refresh token.
- The per-IP rate limit is in memory, so it works per instance and resets on restart.
- There is no registration endpoint and no per-account login lockout.
- The link in the email points to a page that does not exist (API only).

## Further reading

[CLAUDE.md](CLAUDE.md) holds the detailed design notes: why each decision was made, ordering
pitfalls in the service, and how the tests are set up.

## License

[MIT](LICENSE)
