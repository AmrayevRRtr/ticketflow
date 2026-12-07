# Service security

- Identity alone issues JWT access tokens. Gateway and the servlet services validate HS256, the configured issuer and the token lifetime. Set `JWT_SECRET`, `JWT_ISSUER` and `JWT_TTL_MINUTES` on every process.
- `common` supplies the servlet resource server. Use `@PreAuthorize("hasRole('ADMIN')")` or `hasAnyRole` for method authorization.
- Read the authenticated UUID with `CurrentUser.from(authentication).userId()`. Get the resource owner from the database and use `ownsOrAdmin(ownerId)` for the existing owner-or-admin policies. Scope list queries by owner unless the caller is an administrator.
- The booking-to-catalog quote call forwards the original Bearer header and correlation ID. Gateway also forwards both.
- Register, login and refresh are public POST routes. Health and OpenAPI are public reads. The Prometheus scrape endpoint remains accessible to the Compose scraper.
- Roles in access tokens are a snapshot. Identity applies current roles when minting a token on login or refresh. Logout revokes the submitted refresh token. Previously issued access tokens expire on their own.
- Put `@Audited("ACTION_NAME")` on a sensitive servlet service method with the target UUID as an argument. The aspect logs successful operations with actor, action, target and correlation ID. Identity enables JSON logs for the audit fields.
- See [the access matrix](security-matrix.md) and [the auth demo requests](../http/auth.http).
