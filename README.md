# Catalogue

The Catalogue microservice for the Corpoário digital atelier platform, built
with Java 25 and Quarkus.

## Requirements

- JDK 25
- Maven 3.9 or later
- Docker with Docker Compose

## Run in development mode

Create a `.env` file in the project root with a local PostgreSQL password:

```dotenv
DB_PASSWORD=local-password
```

Load the variables into your shell, then start the database and application:

```bash
set -a
. ./.env
set +a

docker compose up -d
mvn quarkus:dev
```

Catalogue verifies the JWTs issued by Users, so before starting it, set
`JWT_PUBLIC_KEY_LOCATION` to the public key that matches Users' signing key (for
example, `export JWT_PUBLIC_KEY_LOCATION="file:///path/to/users-public.pem"`).
See [Authentication](#authentication).

To stop the database without deleting its data, run `docker compose down`. See
[the Docker documentation](documentation/docker.md) and
[database documentation](documentation/database.md) for details.

In development mode, Swagger UI is available at
`http://localhost:8080/q/swagger-ui`. Health checks and Prometheus metrics are
available at `/q/health` and `/q/metrics`.

## Authentication

`POST /collages` requires a JWT in the `Authorization: Bearer <token>` header.
`GET /collages`, `GET /collages/{id}` and `GET /artist-profile` stay public: they
work without a token and ignore an invalid or expired one, so someone whose
token has expired can still browse the catalogue.
Tokens are issued by Users at `POST /login`; Catalogue only verifies them, so it
needs just Users' **public** key. Never copy the private key into this service.

| Setting | Value |
| --- | --- |
| `JWT_PUBLIC_KEY_LOCATION` | Location of Users' public key (required in development and production). |
| Issuer | `users` |
| Expiration | Checked without clock skew, so keep service clocks synchronised. |

| Status | Meaning |
| --- | --- |
| `401 Unauthorized` | The token is missing, malformed, expired, signed by another key or issued by another issuer. The response has no body, only a `WWW-Authenticate: Bearer` header. |
| `403 Forbidden` | The token is valid but its `groups` claim does not include the role required by the endpoint. The response has no body. |

Endpoints are denied by default: each one must declare `@PermitAll` (public) or
`@Authenticated`/a role (protected), so a new endpoint without an annotation is
not exposed by accident.

Access is role-based. The roles are the values of the token's `groups` claim,
which Users sets to the account role. `POST /collages` requires `ARTIST`; the
`GET` endpoints stay public.

Roles come from the token as issued, so they alone cannot tell whether the
account is still active. `POST /collages` therefore also asks Users, as
described below. Do not log bearer tokens. To try it in Postman, log in through
Users, then paste the response token into the `userToken` variable of the Local
environment.

## Publishing and the Users service

After the token and the `ARTIST` role are accepted and the body is valid,
`POST /collages` asks Users whether the account may publish. Catalogue calls
`GET /internal/artist-authorisation` on Users through a Quarkus REST Client and
forwards the caller's token in the `Authorization` header. Users looks the
account up in its own database and confirms that it is active and has the
`ARTIST` role. Neither a role nor an identifier in the request body or the token
is trusted. The collage is saved only when Users answers `204 No Content`.
`GET` endpoints never call Users, so they keep working when it is down.

| Users answers | `POST /collages` answers |
| --- | --- |
| `204 No Content` | `201 Created` |
| `401 Unauthorized` | `401 Unauthorized`: Users did not accept the credential. The response has the error body and the `WWW-Authenticate: Bearer` header. |
| `403 Forbidden` | `403 Forbidden`: the account is not an active artist. |
| Any other status, or no connection | `503 Service Unavailable`. |
| No answer within the read timeout | `504 Gateway Timeout`. |

These responses have the body `{"status": 503, "error": "...", "message": "..."}`
and never include the token or account data. In every case the collage is not
saved. Catalogue never reads Users' database.

Catalogue logs a warning for a `401` from Users (it usually means the public key
or the clocks differ), an unexpected status, a connection failure or a timeout.
The log has only the outcome, never the token. Only a read timeout gives `504`;
failing to connect in time gives `503`.

| Setting | Default | Meaning |
| --- | --- | --- |
| `USERS_URL` | `http://localhost:8081` in development; required in production (startup fails without it) | Base address of Users. |
| `USERS_CONNECT_TIMEOUT_MS` | `2000` | Time to establish the connection. |
| `USERS_READ_TIMEOUT_MS` | `3000` | Time to wait for Users' answer. |

### Run both services

Each service has its own PostgreSQL database; they share nothing but the HTTP
contract and Users' public key.

1. Start Users as described in its README (database on port `5434`, application
   on `http://localhost:8081`, with its signing key pair).
2. Start Catalogue as described above (database on port `5432`, application on
   `http://localhost:8080`), with `JWT_PUBLIC_KEY_LOCATION` pointing to Users'
   public key.
3. Log in through Users, then send the returned token to `POST /collages`.

Stopping Users makes `POST /collages` answer `503` while the `GET` endpoints
keep working.

## Run the tests

```bash
mvn test
```

Tests run against a disposable PostgreSQL container started automatically by
Quarkus Dev Services, so Docker must be running. They never use the development
database or `DB_URL`. If the Docker socket is not at the default location (for
example, with Colima), set `DOCKER_HOST` and
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` first.

The security tests are in `ApiSecurityTest`. They sign tokens with keys generated
for the run and use a real HTTP server in place of Users, so they need neither
the Users service nor any key file. They cover forged tokens (unsigned, HMAC,
altered payload, not yet valid), credentials sent through unsupported channels,
role handling (only the `groups` claim counts, case-sensitively, and never the
request body), unsupported write methods, and that tokens never appear in error
responses or in the log.
