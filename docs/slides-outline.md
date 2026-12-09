# TicketFlow defence outline

| Slide | Speaker | Content |
| --- | --- | --- |
| 1. Problem | Zhanel (C) | Show organisers publish seats. Attendees book seats and track their payments. |
| 2. Context map | Zhanel (C) | Catalog, Booking, Payment and Identity. Show who owns each aggregate. |
| 3. Architecture | Zhanel (C) | Gateway, Docker Compose, PostgreSQL per service, synchronous catalog quote and asynchronous Kafka events. |
| 4. ADR 0002 | Dilshat (A) | HS256 and JWT validation at the gateway and in each service. Show the trust boundary. |
| 5. Access rules | Dilshat (A) | ATTENDEE, ORGANISER and ADMIN. Show 401 without a token, 403 with a valid token and insufficient access, and a successful owner request. Explain refresh rotation and audit correlation. |
| 6. ADR 0003 | Darya (B) | Trace the booking saga. Show seat hold, payment, confirmation and compensation after a decline. |
| 7. Cancellation | Darya (B) | Compare a distant show with a show starting in two hours. Both release seats. The configured refund window determines the payment result. |
| 8. Live demo | All | C starts the stack. A runs auth. B runs the booking flows. D shows the metrics, logs and test evidence. |
| 9. Tests and CI | Ruslan (D) | Show unit, MVC and Testcontainers coverage, then the latest CI result and active Prometheus targets. |

Use the sequence diagrams in [flow.md](flow.md), the [access matrix](security-matrix.md), and the [demo run order](demo-script.md). Confirm the latest CI result and rehearsal outcomes before putting them on the slides.


## Peer-evaluation evidence

Run `python scripts/peer_evaluation.py origin/main` from the repo to get weekly counts per team member. An optional revision range limits the report. Weeks start Monday in UTC+05:00. Merge commits are skipped, known author aliases are grouped, and files are counted once per member per week. The report complements review, debugging and demo work when filling out the peer form.
