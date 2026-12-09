# Service security

- Identity alone issues JWT access tokens. Gateway and the servlet services validate HS256, the configured issuer and the token lifetime. Set `JWT_SECRET`, `JWT_ISSUER` and `JWT_TTL_MINUTES` on every process.
- `common` supplies the servlet resource server. Use `@PreAuthorize("hasRole('ADMIN')")` or `hasAnyRole` for method authorization.
- Read the authenticated UUID with `CurrentUser.from(authentication).userId()`. Get the resource owner from the database and use `ownsOrAdmin(ownerId)` for the existing owner-or-admin policies. Scope list queries by owner unless the caller is an administrator.
- The booking-to-catalog quote call and the gateway forward the original Bearer header and correlation ID.
- Register, login and refresh are public POST routes. Health and OpenAPI are public reads. The Prometheus scrape endpoint remains accessible to the Compose scraper.
- Roles in access tokens are a snapshot. Identity applies current roles when minting a token on login or refresh. Logout revokes the submitted refresh token. Previously issued access tokens expire on their own.
- Put `@Audited("ACTION_NAME")` on a sensitive servlet service method with the target UUID as an argument. It logs successful operations with actor, action, target and correlation ID.

## Login from a local Compose stack

Use a [local demo user](../README.md) and enter its password from the README.

```sh
curl -fsS http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"attendee@ticketflow.test","password":"<demo password>"}'

curl -fsS http://localhost:8080/api/v1/users/me \
  -H 'Authorization: Bearer <accessToken from login>'

curl -fsS http://localhost:8080/api/v1/auth/refresh \
  -H 'Content-Type: application/json' \
  -d '{"refreshToken":"<refreshToken from login>"}'
```

Use the new access and refresh tokens from the last response. The previous refresh token now returns 401. [The auth HTTP collection](../http/auth.http) also covers logout and the revoked token. See [the access matrix](security-matrix.md) for endpoint rules.
