# ADR 0001 — TicketFlow libraries

**Status** — Proposed

## Context

TicketFlow uses Java 21 and Spring Boot 3. The shared Maven parent declares the versions used across the modules.

## Decision

Use Spring Boot 3.5.15 with Spring Cloud 2025.0.3, which is based on that Boot release. Use springdoc-openapi 2.8.17, from a version range compatible with Boot 3.5.

| Library | Reason |
| --- | --- |
| Spring Cloud Gateway | Route traffic to the four services from a single reactive entry point. |
| springdoc-openapi | Generate OpenAPI documents and aggregate them in the gateway Swagger UI. |
| MapStruct | Generate compile-time mappings between API, domain and persistence models. |
| Resilience4j | Open the circuit and serve a fallback when Booking cannot get a Catalog quote. |
| Testcontainers | Test with disposable PostgreSQL and Kafka instances. |
| Caffeine | Bound the size and lifetime of the local cache for show details. |
| Spring Kafka | Produce and consume Kafka records and configure retries and dead-letter handling. |
| Flyway | Apply versioned PostgreSQL schema migrations. |
| PostgreSQL JDBC | Connect each servlet service to its own PostgreSQL database. |
| Micrometer Prometheus | Expose application and JVM metrics to Prometheus through Actuator. |
| JUnit 5 and Mockito | Run tests and isolate application collaborators through the Boot test starter. |

Resilience4j, Testcontainers and Caffeine are reserved for the phases that use them. Module POMs declare their dependencies when required.

[Spring Cloud 2025.0.3 release notes](https://spring.io/blog/2026/06/11/spring-cloud-2025-0-3-aka-northfields-has-been-released/) · [springdoc-openapi compatibility matrix](https://springdoc.org/v2/faq.html)
