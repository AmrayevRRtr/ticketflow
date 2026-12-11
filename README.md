# TicketFlow

TicketFlow is an event ticketing system. Attendees book seats for shows through a single API gateway. Catalog, Booking, Identity and Payment are separate Spring Boot services.

## Prerequisites

- Git, Docker Engine or Docker Desktop, and the Docker Compose plugin. Start Docker before building the stack.
  Tests that use Testcontainers are skipped when Docker is not running, and the end-to-end test runs only with `mvn -pl gateway -am verify -Pe2e` (requires running Docker and a free port 8080).
- Java 21 and Maven for running the tests from the host.
- Host port 8080 for the gateway. The optional debug configuration also uses ports 9090 and 9094.

## Start the application

From the repository root of a fresh clone, copy the example environment and start the stack.

```sh
cp .env.example .env && docker compose up --build
```

Compose starts PostgreSQL, Kafka, the four business services, the gateway and Prometheus. In a second terminal, check that all eight containers are healthy and that the gateway reports `UP`.

```sh
docker compose ps
curl -fsS http://localhost:8080/actuator/health/readiness
```

Keep `.env` local. Its example values are for local development. Set your own database passwords and JWT secret for shared environments.

| Endpoint | URL |
| --- | --- |
| API gateway | <http://localhost:8080> |
| Aggregated Swagger UI | <http://localhost:8080/swagger-ui.html> |
| Gateway readiness | <http://localhost:8080/actuator/health/readiness> |
| Prometheus targets (debug configuration) | <http://localhost:9090/targets> |
| Grafana, dashboard TicketFlow (debug configuration) | <http://localhost:3000> |

Use the debug override to expose Prometheus and the Kafka listener on loopback.

```sh
docker compose -f docker-compose.yml -f infra/compose.debug.yml up --build -d
```

The default stack also allows a targets check from inside the Compose network.

```sh
docker compose exec -T prometheus wget -qO- 'http://127.0.0.1:9090/api/v1/targets?state=active'
```

Run `docker compose down` to stop the stack and keep its local data.

## Try a booking

Identity seeds the following local accounts. Each uses the demo password `LocalDemo123!`.

| Email | Role |
| --- | --- |
| `admin@ticketflow.test` | ADMIN |
| `organiser@ticketflow.test` | ORGANISER |
| `attendee@ticketflow.test` | ATTENDEE |

In Swagger UI, select Identity and use `POST /api/v1/auth/login` to get an access token. Select the service you want to try and paste that token into **Authorize**.

- Run the requests from top to bottom in IntelliJ's HTTP client for a successful purchase and a declined payment. Poll the booking until the asynchronous workflow reaches its final status. [Booking walkthrough](http/bookings.http)
- Explore the service API requests. [Identity](http/auth.http) · [Catalog](http/catalog.http) · [Payment](http/payments.http)
- Inspect health checks, metrics and request logs. If you publish a manual `BookingCancelled` event to demonstrate a refund, include `"refundEligible": true`. [Observability demo](docs/demo-script.md)
- In Compose, set `REFUND_WINDOW_HOURS` in `.env` and recreate `booking-service` to change the 24-hour refund threshold. [Booking flow](docs/flow.md)

## Build and test

With Docker running, run the full Maven reactor or one service with its dependencies.

```sh
mvn verify
mvn -pl catalog-service -am verify
```

`verify` runs unit tests, MVC slice tests and Testcontainers integration tests. Use the booking walkthrough for the full-stack demo. See [the testing guide](docs/testing.md) for module test setup.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Compose reports a missing variable | Run from the repository root and check that `.env` contains the values from `.env.example`. |
| Port 8080 is already in use | Stop the process or Compose stack using that port and start TicketFlow again. |
| A container is unhealthy | Use `docker compose ps` and `docker compose logs <service>`. PostgreSQL and Kafka must pass their checks before the services start. |
| Login or database initialization fails | Use the local demo account for app login. PostgreSQL initializes its database users on first startup, so database passwords must match the roles in the existing volume. |
| An API request returns 401 or 403 | Log in again for a fresh token after a 401. For 403, check the role and resource ownership. See [service security](docs/security.md). |
| Booking returns 503 for a quote | Check Catalog readiness and logs, then retry after the time in the `Retry-After` header. |

## Contributing

Enable the commit hooks once per clone.

```sh
git config core.hooksPath .githooks
```

Open feature-branch pull requests against `main`. CI runs `mvn verify` and checks the new commits and changes. [Hook instructions](.githooks/README.md) · [CI workflow](.github/workflows/ci.yml)

See the [team and ownership list](TEAM.md), [service contract](docs/contract.md), [architecture](docs/architecture.md) and [library decisions](docs/adr/0001-libraries.md).

### Source attribution

For any external code used or adapted in the project, record the source URL, version or commit, license and affected repository paths in this section. Keep any notices required by the license. For code reused from your own SIS work, identify the assignment in the commit message. Library documentation is linked from [ADR 0001](docs/adr/0001-libraries.md).

## Code freeze checklist

- Merge the reviewed release changes and run `mvn verify` on the exact `main` commit selected for release.
- From a fresh clone, start Compose with the example environment, wait for eight healthy containers and run the booking and observability demos.
- Check the release diff and tracked files for secrets, local `.env` files and agent configuration files.
- Check the repository layout. Keep the root `pom.xml`, `common/`, `gateway/`, the four services and their Dockerfiles, `docker-compose.yml`, `.env.example`, `infra/`, `http/`, `README.md` and `TEAM.md`. The `docs/` directory contains the architecture, service contract, booking flow and at least two ADRs.
- Tag the verified commit `v1.0.0` and push the tag at least 24 hours before the defence slot. Confirm the remote tag points to the verified commit.
