# Access matrix

This review follows [contract v1.5](contract.md#4-rest-contract-all-through-the-gateway-token-required-unless-public). The table assumes valid input and an existing resource. Protected requests without a valid JWT return 401. A caller without the required role or ownership receives 403. Business checks may still return 404, 409 or other documented responses.

## Identity

All routes below have the `/api/v1` prefix.

| Endpoint | Anonymous | ATTENDEE | ORGANISER | ADMIN |
| --- | --- | --- | --- | --- |
| POST /auth/register | 201 | 201 | 201 | 201 |
| POST /auth/login | 200 | 200 | 200 | 200 |
| POST /auth/refresh | 200 | 200 | 200 | 200 |
| POST /auth/logout | 401 | 204 | 204 | 204 |
| GET /users/me | 401 | 200 | 200 | 200 |
| PUT /users/me | 401 | 200 | 200 | 200 |
| GET /users/me/logins | 401 | 200 | 200 | 200 |
| GET /users | 401 | 403 | 403 | 200 |
| PUT /users/{id}/roles | 401 | 403 | 403 | 200 |

Refresh accepts an unused, unexpired token in the body. Logout can revoke a refresh token belonging to the authenticated caller.

## Business services

| Service | Endpoints under /api/v1 | Authorized caller |
| --- | --- | --- |
| Catalog | GET /shows, GET /shows/{id}, GET /shows/{id}/seats, GET /shows/{id}/quote | ATTENDEE, ORGANISER or ADMIN |
| Catalog | POST /shows | ORGANISER or ADMIN. The authenticated subject becomes the owner. |
| Catalog | PUT /shows/{id}, POST /shows/{id}/seats, POST /shows/{id}/publish, DELETE /shows/{id} | Owning ORGANISER or ADMIN |
| Booking | POST /bookings | ATTENDEE. The booking is assigned to the authenticated subject. |
| Booking | GET /bookings | ATTENDEE sees own bookings. ADMIN sees all. |
| Booking | GET /bookings/{id}, GET /bookings/{id}/items, POST /bookings/{id}/cancel | Owner or ADMIN |
| Booking | GET /bookings/stats | ADMIN |
| Payment | GET /payments/{id}, GET /payments/by-booking/{bookingId}, GET /payments/{id}/attempts | Owner or ADMIN |
| Payment | GET /payments | Callers see their own payments. ADMIN sees all. |
| Payment | POST /payments/{id}/refund, GET /payments/stats | ADMIN |

## Review evidence and remaining coverage

The controllers use method-level roles. The application services apply ownership and scope list queries. Each business service and Identity has MVC 401/403 tests and at least one Testcontainers IT. The listed tests exercise representative branches of the rules.

| Area | Evidence | Remaining check |
| --- | --- | --- |
| Gateway | `GatewayApplicationTest` covers missing and malformed tokens, each public auth POST, protected logout, CORS, health, Swagger and correlation ID propagation. | Rehearse CORS and correlation ID with the deployed configuration if its origin differs from the test configuration. |
| Identity (A) | `IdentityWebTest` covers anonymous profile access and attendee access to the admin list. `IdentityIT` exercises login, profile, search, role updates and refresh rotation. | Role updates also return 403 for both non-admin roles in the MVC test. |
| Catalog (C) | `CatalogControllerTest` covers 401, attendee create denial and application ownership denial. `CatalogServiceTest` exercises the ownership rule. | Expand cross-owner MVC assertions to seat generation, publish and delete. |
| Booking (B) | `BookingControllerTest` covers 401, wrong roles and cross-owner detail access. `BookingServiceTest` covers owner/admin access. | Extend cross-owner denial coverage to items and cancellation. The HTTP demo already exercises cancellation through the gateway. |
| Payment (D) | `PaymentControllerTest` covers 401, refund and stats roles, and cross-owner payment detail. `PaymentServiceTest` verifies list scoping. | Extend cross-owner MVC assertions to by-booking lookup and attempts. |

The gateway also permits the legacy Prometheus scrape path used by Compose. The public business API remains limited to register, login and refresh.
