# Spring Boot Password Reset

A demo Spring Boot REST API that simulates a complete "forgot password" flow.
There is no frontend; use `curl` or the Postman collection in [`postman/`](postman).

## How the flow works

![Password reset flow](docs/password-reset-flow.png)

## Key design decisions

- **No user enumeration:** `/password/forgot` gives the same answer for known and unknown emails,
  and `/password/reset` gives the same error for unknown, used and expired tokens.
- **Tokens are never stored in plain text:** 32 random bytes, only the SHA-256 hash goes into the
  database. They expire after 15 minutes and work once.
- **Single use under concurrency:** the token row is locked (`PESSIMISTIC_WRITE`), so two parallel
  requests cannot both use the same token. A new link or a successful reset closes older tokens.
- **Emails only after commit:** sent from an `@Async` `@TransactionalEventListener(AFTER_COMMIT)`,
  so a rolled-back request sends nothing and a slow SMTP server never blocks the API.
- **Rate limiting in two layers:** per email in the database (one link per minute, five per hour,
  silently) and per IP with Bucket4j (`429` + `Retry-After`).
- **BCrypt's 72-byte limit:** the new password is checked by UTF-8 byte length, not only by
  character count.
- **Email normalization with `Locale.ROOT`:** the default locale breaks `I` → `i` on Turkish JVMs.

Known limitations: access tokens cannot be revoked before they expire, and the per-IP limit is
in memory (per instance). Detailed design notes are in [CLAUDE.md](CLAUDE.md).

## Setup

Requirements: **Java 21** and **Docker**.

```bash
./mvnw spring-boot:run
```

This also starts PostgreSQL (port 5433) and Mailpit from `compose.yaml`; Liquibase creates the
schema and a demo user.

| What | Where |
|------|-------|
| API | http://localhost:8080 |
| Mailpit inbox | http://localhost:8025 |
| Demo user | `testuser@example.com` / `old-password-123` |

Try it:

```bash
curl -X POST localhost:8080/password/forgot -H 'Content-Type: application/json' \
     -d '{"email":"testuser@example.com"}'
# copy the token from the email in Mailpit
curl -X POST localhost:8080/password/reset -H 'Content-Type: application/json' \
     -d '{"token":"<token>","newPassword":"new-password-123"}'
```

Tests: `./mvnw test` (needs Docker for Testcontainers). Settings such as `JWT_SECRET` and the
database URL are in [`application.properties`](src/main/resources/application.properties) and can
be overridden with environment variables; always set your own `JWT_SECRET` outside local development.

## License

[MIT](LICENSE)
