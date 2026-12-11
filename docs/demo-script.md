# Demo script

Target length: 8 minutes. Every step has a time budget, what to run, what to say and what must appear on screen. Run all commands from the repository root. Keep the default `REFUND_WINDOW_HOURS=24`.

| Step | Topic | Budget | Speaker |
| --- | --- | --- | --- |
| 1 | Start and readiness | 0:45 | C |
| 2 | Authentication and roles | 1:00 | A |
| 3 | Successful booking | 1:30 | B |
| 4 | Declined payment, cancellation and refund | 1:45 | B and D |
| 5 | Catalog down, circuit breaker | 1:15 | B |
| 6 | Malformed event, dead-letter topic | 0:45 | B |
| 7 | Prometheus and business metrics | 1:00 | D |
| | Total | 8:00 | |

## Before the demo (not counted)

```sh
cp .env.example .env            # once; never commit .env
docker compose -f docker-compose.yml -f infra/compose.debug.yml up --build -d --wait
docker compose ps               # every service "healthy"
```

Open `http/auth.http`, `http/bookings.http`, `http/bookings-no-refund.http` and `http/observability.http` in the IDE. Open http://localhost:9090/targets in a browser tab. Log in with the three demo users first (admin, organiser, attendee at `@ticketflow.test`, password `LocalDemo123!`), so the tokens are ready.

The saga is asynchronous. After each action repeat the GET until the expected state appears (usually 1 to 3 seconds).

## Step 1. Start and readiness (0:45)

Run: `docker compose ps`, then `curl -fsS http://localhost:8080/actuator/health/readiness`.

Say: one gateway in front of four services, one PostgreSQL with a database per service, Kafka for events.

Expect: all containers `healthy`, gateway returns `{"status":"UP"}`.

## Step 2. Authentication and roles (1:00)

Run `http/auth.http` from register through the attendee's admin-list request.

Say: JWT with roles, validated at the gateway and again in each service.

Expect: registration, login and profile succeed. Anonymous profile returns 401. Admin list as attendee returns 403.

## Step 3. Successful booking (1:30)

Run the success path in `http/bookings.http`: pick a show, create the booking with `tok_ok`, repeat the GET.

Say: booking asks catalog for a price quote over REST, holds the seats, then payment charges the card. All of it is events on Kafka.

Expect: booking `CONFIRMED`, payment `SUCCEEDED`, seats `SOLD`.

## Step 4. Declined payment, cancellation and refund (1:45)

Run in `http/bookings.http`: the booking with `tok_declined`, then cancellation of a confirmed booking for the far show. Then run `http/bookings-no-refund.http` (show starts in about 2 hours).

Say: a failed payment cancels the booking and releases the seats (compensation). Refund happens only if the show starts at least 24 hours away.

Expect:
- declined payment: booking `CANCELLED` with reason `PAYMENT_FAILED`, seats `AVAILABLE`;
- far show: `refundEligible` true, payment `REFUNDED`, seats `AVAILABLE`;
- near show: `refundEligible` false, payment stays `SUCCEEDED`, seats `AVAILABLE`.

## Step 5. Catalog down, circuit breaker (1:15)

```sh
docker compose stop catalog-service
```

Run the catalog-down request in `http/bookings.http` two or three times, then:

```sh
docker compose start catalog-service
```

Wait 10 to 20 seconds and repeat the request.

Say: the breaker opens after repeated failures, so booking answers fast with a clear error instead of hanging.

Expect: `503` with `Retry-After: 10`. After catalog is back, bookings work again.

## Step 6. Malformed event, dead-letter topic (0:45)

```sh
echo 'bad|{not json' | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server kafka:9092 --topic inventory.events \
  --property parse.key=true --property key.separator='|'
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic inventory.events.DLT --from-beginning --timeout-ms 8000
```

Say: a message that cannot be parsed is not retried forever, it goes to the dead-letter topic and the consumer keeps working.

Expect: the bad message is printed from `inventory.events.DLT`. A malformed record can appear once per subscribing consumer group.

## Step 7. Prometheus and business metrics (1:00)

Open http://localhost:9090/targets, then run the queries from `http/observability.http`.

Say: every service exposes metrics with an `application` tag. Business counters: `bookings_total`, `payments_processed_total` (tag `result`), `seats_held_total`, `users_registered_total`.

Expect: six targets `up` and counters with data after the earlier steps.

Optional: the same metrics are on the Grafana dashboard TicketFlow at http://localhost:3000.

## If something goes wrong during the demo

| Problem | Quick fix |
| --- | --- |
| Booking stays `PENDING` | Wait 3 seconds and repeat the GET. If still pending, check `docker compose logs booking-service payment-service`. |
| 401 on every request | The token expired. Log in again and update the token variable. |
| Port 8080 busy | Stop the other process or `docker compose down`, then start again. |
| Catalog does not recover | Wait the full 10 seconds of the open breaker, then retry. |
| A service is `unhealthy` | `docker compose restart <service>` and wait for `healthy`. |

## After the demo

```sh
docker compose -f docker-compose.yml -f infra/compose.debug.yml down   # add -v to also drop the volumes
```

## Extra checks (not part of the 8 minutes)

### Liveness and readiness probes

```sh
for s in gateway identity-service catalog-service booking-service payment-service; do
  echo "$s $(docker compose exec -T $s curl -s http://127.0.0.1:8080/actuator/health/liveness) \
$(docker compose exec -T $s curl -s http://127.0.0.1:8080/actuator/health/readiness)"
done
```

Expected: `{"status":"UP"} {"status":"UP"}` for all five.

Readiness includes the database. Stop PostgreSQL and check the HTTP codes:

```sh
docker compose stop postgres
docker compose exec -T payment-service curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/actuator/health/liveness   # 200
docker compose exec -T payment-service curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness  # 503
docker compose start postgres   # readiness returns to 200 after a few seconds
```

The four database services return readiness 503 while liveness stays 200. Gateway readiness checks its own state.

### Prometheus scrapes all 6 targets

Open <http://localhost:9090/targets>, or:

```sh
curl -s 'http://localhost:9090/api/v1/targets?state=active' \
  | python3 -c "import json,sys;[print(t['labels']['instance'],t['health']) for t in json.load(sys.stdin)['data']['activeTargets']]"
```

Expected: `gateway:8080`, `identity-service:8080`, `catalog-service:8080`, `booking-service:8080`, `payment-service:8080` and `localhost:9090` (Prometheus itself), all `up`.

### Business metrics

Query in the Prometheus UI (Graph tab):

| Query | Expected |
| --- | --- |
| `payments_processed_total` | 3 series, `result` = succeeded, failed, refunded; `application="payment-service"`; 0 before the first payment |
| `sum by (result) (increase(payments_processed_total[5m]))` | payments per result in the last 5 minutes |
| `users_registered_total` | `application="identity-service"` |
| `seats_held_total`, `bookings_total` | catalog and booking |
| `count by (application) (jvm_info)` | one series per service: every meter carries the `application` tag |

The booking counter is exported as `bookings_total`.

### Follow one request by its correlation id

```sh
CID=demo-$(date +%s)
TOKEN=$(curl -s -H "X-Correlation-Id: $CID" -H 'Content-Type: application/json' \
  -d '{"email":"attendee@ticketflow.test","password":"LocalDemo123!"}' \
  http://localhost:8080/api/v1/auth/login | python3 -c 'import json,sys;print(json.load(sys.stdin)["accessToken"])')
curl -si -H "X-Correlation-Id: $CID" -H "Authorization: Bearer $TOKEN" 'http://localhost:8080/api/v1/payments?size=5' \
  | grep -i x-correlation-id                    # the same id comes back
for s in gateway identity-service catalog-service booking-service payment-service; do
  echo "== $s"; docker compose logs --no-log-prefix $s | grep "$CID"
done
```

Expected: JSON (ECS) log lines such as `"message":"GET /api/v1/payments ...","correlationId":"demo-..."` in identity-service and payment-service. Without the header, the gateway creates an id and returns it in `X-Correlation-Id`.

Through the booking flow (`POST /api/v1/bookings`) the same id also reaches catalog (REST quote call, forwarded by the RestClient interceptor) and payment (Kafka header `X-Correlation-Id`).

## Payment flow over Kafka (without catalog and booking)

For a standalone payment check, publish a SeatsHeld event by hand. Change `tok_ok` to `tok_declined` or `tok_flaky`:

```sh
BOOKING=$(uuidgen | tr A-Z a-z); TOKEN=tok_ok
printf 'X-Correlation-Id:manual-%s#%s|{"eventType":"SeatsHeld","messageId":"%s","occurredAt":"2026-12-08T10:00:00Z","bookingId":"%s","userId":"00000000-0000-0000-0000-00000000c001","showId":"%s","seatIds":["%s"],"totalMinor":40000,"currency":"KZT","paymentToken":"%s"}\n' \
  "$TOKEN" "$BOOKING" "$(uuidgen | tr A-Z a-z)" "$BOOKING" "$(uuidgen | tr A-Z a-z)" "$(uuidgen | tr A-Z a-z)" "$TOKEN" \
  | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
      --topic inventory.events --property parse.headers=true --property headers.delimiter='#' \
      --property parse.key=true --property key.separator='|'
```

Watch the result and the attempts:

```sh
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic payment.events --from-beginning --property print.key=true --property print.headers=true   # Ctrl+C to stop
docker compose exec -T postgres psql -U postgres -d payment_db -c \
  "select p.booking_id, p.status, p.failure_reason, count(a.id) attempts from payments p join payment_attempts a on a.payment_id = p.id group by 1, 2, 3;"
```

| Token | payment.events | Database |
| --- | --- | --- |
| `tok_ok` | `PaymentSucceeded` | SUCCEEDED, 1 attempt |
| `tok_declined` | `PaymentFailed`, `"reason":"CARD_DECLINED"` | FAILED, 1 attempt (no retry) |
| `tok_flaky` | `PaymentSucceeded` | SUCCEEDED, 3 attempts (two PROVIDER_ERROR, then approved) |

- Send the same command again with the same `BOOKING`: the repeated event is skipped by idempotent processing.
- The header `X-Correlation-Id:manual-<token>` appears on the result event and as `correlationId` in `docker compose logs payment-service`.
- `payments_processed_total` in Prometheus grows by result.

Refund through a cancellation (payment must be SUCCEEDED):

```sh
printf '%s|{"eventType":"BookingCancelled","messageId":"%s","occurredAt":"2026-12-08T10:05:00Z","bookingId":"%s","userId":"00000000-0000-0000-0000-00000000c001","showId":"%s","seatIds":[],"reason":"USER_REQUEST","refundEligible":true}\n' \
  "$BOOKING" "$(uuidgen | tr A-Z a-z)" "$BOOKING" "$(uuidgen | tr A-Z a-z)" \
  | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
      --topic booking.events --property parse.key=true --property key.separator='|'
```

Expected: status REFUNDED, refund reason `Booking cancelled: USER_REQUEST`, `payments_processed_total{result="refunded"}` +1.

### DLT on the local demo broker

Malformed event: `echo 'bad|{not json' | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic inventory.events --property parse.key=true --property key.separator='|'` goes straight to `inventory.events.DLT` (read it with the consumer command above and `--topic inventory.events.DLT`). A malformed record can appear once per subscribing consumer group. Verify the demo payload is present.
