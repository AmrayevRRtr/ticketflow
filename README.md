# TicketFlow

TicketFlow is an event ticketing system with four Spring Boot services behind a single API gateway.

## Run locally

Use Docker with the Compose plugin. Run these commands from the repository root.

```sh
cp .env.example .env
docker compose up --build -d
docker compose ps
curl -fsS http://localhost:8080/actuator/health/readiness
```

The values in `.env.example` are placeholders for local development. Replace the passwords and JWT secret for shared environments and keep `.env` out of Git.

- Gateway at <http://localhost:8080>
- Aggregated Swagger UI at <http://localhost:8080/swagger-ui.html>
- Gateway readiness at <http://localhost:8080/actuator/health/readiness>

Identity exposes registration, login, profile and user administration through the gateway. Run [the auth demo](http/auth.http) from IntelliJ's HTTP client.

The Identity migration seeds three accounts for local demonstrations. Each uses the demo password `LocalDemo123!`.

| Email | Role |
| --- | --- |
| `admin@ticketflow.test` | ADMIN |
| `organiser@ticketflow.test` | ORGANISER |
| `attendee@ticketflow.test` | ATTENDEE |

See [service security](docs/security.md) for token settings and access rules.

Inspect the Prometheus targets from inside the Compose network.

```sh
docker compose exec prometheus wget -qO- 'http://127.0.0.1:9090/api/v1/targets?state=active'
```

For local debugging, this override publishes the Kafka listener on port 9094 and the Prometheus UI on port 9090. Both ports bind only to loopback.

```sh
docker compose -f docker-compose.yml -f infra/compose.debug.yml up --build -d
```

Use `docker compose down` to stop the default stack.

## Build and test

With Java 21 and Maven installed, run `mvn verify` from the repository root. To verify a service and its dependencies, run `mvn -pl catalog-service -am verify`.

## Team and design

- [Team and ownership](TEAM.md)
- [Service contract](docs/contract.md)
- [Architecture](docs/architecture.md)
- [Library decisions](docs/adr/0001-libraries.md)
