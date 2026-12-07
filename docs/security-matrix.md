# Access matrix

The table assumes a valid request and existing resource. Domain conflicts may return a different response after authorization. An absent or invalid access token yields 401 on protected routes. A valid token without the required role or ownership yields 403.

| Identity endpoint | Anonymous | ATTENDEE | ORGANISER | ADMIN |
| --- | --- | --- | --- | --- |
| POST /api/v1/auth/register | 201 | 201 | 201 | 201 |
| POST /api/v1/auth/login | 200 | 200 | 200 | 200 |
| POST /api/v1/auth/refresh | 200 | 200 | 200 | 200 |
| POST /api/v1/auth/logout | 401 | 204 | 204 | 204 |
| GET /api/v1/users/me | 401 | 200 | 200 | 200 |
| PUT /api/v1/users/me | 401 | 200 | 200 | 200 |
| GET /api/v1/users/me/logins | 401 | 200 | 200 | 200 |
| GET /api/v1/users | 401 | 403 | 403 | 200 |
| PUT /api/v1/users/{id}/roles | 401 | 403 | 403 | 200 |

Refresh requires the current unused token in the request body. Logout can revoke a refresh token belonging to the caller.

The service owners can apply the following contract rules when their business endpoints are ready.

| Operation | Authorized caller |
| --- | --- |
| Read or quote shows | Any of the three roles |
| Create a show | ORGANISER or ADMIN |
| Edit, publish, delete a show, or generate seats | Owning ORGANISER or ADMIN |
| Create and list bookings | ATTENDEE creating or listing their own bookings. ADMIN can list all bookings. |
| Look up or cancel a booking, or list its items | Owner or ADMIN |
| Read payments or attempts | Owner or ADMIN. List queries are scoped to the owner unless the caller is ADMIN. |
| Refund a payment or view booking/payment statistics | ADMIN |
