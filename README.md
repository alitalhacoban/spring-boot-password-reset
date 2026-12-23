# Spring Boot Password Reset

A small Spring Boot REST API that implements a complete and secure "forgot password" flow.
There is no frontend: use `curl` or the [Postman collection](postman).

**Stack:** Java 21, Spring Boot 4, Spring Security (JWT), PostgreSQL, Liquibase, Bucket4j, Testcontainers

## How it works

```mermaid
sequenceDiagram
    actor User
    participant API
    participant DB as PostgreSQL
    participant Mail as Mailpit

    User->>API: POST /password/forgot
    API->>DB: Save SHA-256 hash of a random token
    API-->>User: 200, same answer for any email
    API-)Mail: Reset link (after commit)

    User->>API: POST /password/reset
    API->>DB: Lock token, check it, save new password
    API-->>User: 200, or 400 if the token is invalid
    API-)Mail: "Your password was changed"

    User->>API: POST /auth/login
    API-->>User: 200 + JWT
```

## Quick start

You need **Java 21** and **Docker**.

```bash
./mvnw spring-boot:run
```

This also starts PostgreSQL and Mailpit, and creates a demo user.

**1. Request a reset link**

```bash
curl -X POST localhost:8080/password/forgot -H 'Content-Type: application/json' \
     -d '{"email":"testuser@example.com"}'
```

**2. Set a new password.** Open Mailpit at http://localhost:8025 and copy the `token` value from
the link in the email. Do not click the link: it points to a frontend page that this demo does not have.

```bash
curl -X POST localhost:8080/password/reset -H 'Content-Type: application/json' \
     -d '{"token":"<token>","newPassword":"new-password-123"}'
```

**3. Log in with the new password**

```bash
curl -X POST localhost:8080/auth/login -H 'Content-Type: application/json' \
     -d '{"email":"testuser@example.com","password":"new-password-123"}'
```

To start again with the original password (`old-password-123`), delete the data with
`docker compose down -v`.

## Key design decisions

- **No user enumeration:** known and unknown emails get the same response, and so do unknown, used
  and expired tokens.
- **Hashed tokens:** only the SHA-256 hash is stored. A token expires after 15 minutes.
- **Single use:** the token row is locked, so two parallel requests cannot both use it.
- **Emails after commit:** a rolled-back request sends nothing, and slow SMTP does not block the API.
- **Two rate limits:** per email (one link per minute, five per hour) and per IP (`429` + `Retry-After`).

<details>
<summary>Smaller details and known limitations</summary>

- BCrypt reads at most 72 bytes, so the new password is checked by UTF-8 byte length too.
- Emails are lowercased with `Locale.ROOT`, because the default locale breaks `I` → `i` on Turkish JVMs.
- Access tokens cannot be revoked before they expire.
- The per-IP limit is in memory, so each instance counts separately.

</details>

## Tests and configuration

```bash
./mvnw test   # needs Docker for Testcontainers
```

Settings are in [`application.properties`](src/main/resources/application.properties) and most can be
overridden with environment variables. Always set your own `JWT_SECRET` outside local development.

## License

[MIT](LICENSE)
