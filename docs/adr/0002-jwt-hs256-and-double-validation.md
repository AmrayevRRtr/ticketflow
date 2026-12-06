# ADR 0002: HS256 access tokens and validation in every service

## Context

TicketFlow accepts requests through a reactive Spring Cloud Gateway. Booking also calls Catalog directly to obtain a quote. Identity is the only component that creates user credentials.

## Decision

Identity signs short-lived access tokens using HS256 and an environment-provided key. Tokens carry a UUID subject, email and roles. Gateway validates a bearer token before routing and forwards it unchanged. Each servlet service validates it again and authorizes methods using the token roles and resource ownership. Identity rotates opaque refresh tokens and stores their SHA-256 hashes.

## Alternatives considered

Gateway-only validation would leave direct service-to-service requests without the same authentication. RS256 would separate signing and verification keys, at the cost of distributing public keys and managing key rotation. HS256 meets the project requirements with fewer moving parts.

## Consequences

Every verifier needs access to the shared signing key. Changes to roles take effect for newly issued access tokens. Expiring access tokens limits the lifetime of stale permissions. A database row lock serializes refresh attempts so only one caller can consume a token.
