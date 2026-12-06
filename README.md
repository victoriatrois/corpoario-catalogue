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
`GET /collages`, `GET /collages/{id}` and `GET /artist-profile` stay public.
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

Roles are read from the token as issued, so Catalogue does not check that the
account is still active. The check with Users is handled separately. Do not log
bearer tokens. To try it in Postman,
log in through Users, then paste the response token into the `userToken`
variable of the Local environment.

## Run the tests

```bash
mvn test
```

Tests run against a disposable PostgreSQL container started automatically by
Quarkus Dev Services, so Docker must be running. They never use the development
database or `DB_URL`. If the Docker socket is not at the default location (for
example, with Colima), set `DOCKER_HOST` and
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` first.
