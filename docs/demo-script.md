# Demo script

Start from a clean checkout with the merged Booking and Catalog saga handlers. Keep the default `REFUND_WINDOW_HOURS=24`. Run all Compose commands against the same project.

| Step | Run | Expected result |
| --- | --- | --- |
| 1 | Start Compose with the commands below. Open [observability.http](../http/observability.http) and run readiness. | Gateway returns `UP`. |
| 2 | Run [auth.http](../http/auth.http) from register through the attendee's admin-list request. | Registration, login and profile succeed. Anonymous profile returns 401. Admin list as attendee returns 403. |
| 3 | In [bookings.http](../http/bookings.http), log in with the three demo users and run the success path. | Booking becomes CONFIRMED, payment SUCCEEDED, seats SOLD. |
| 4 | In the same file, run cancellation with refund and the declined payment. Then run [bookings-no-refund.http](../http/bookings-no-refund.http). | The far show refunds, the near show does not, the declined payment cancels the booking. The respective seats become AVAILABLE. |
| 5 | Run the catalog-down request in bookings.http. Start Catalog again and wait for recovery. | Booking returns 503 with `Retry-After: 10`. |
| 6 | Run the malformed Kafka event command in the DLT section below. | The demo event appears on `inventory.events.DLT`. |
| 7 | Run the Prometheus requests in observability.http. | All six targets are up and the business counters have data. |

The saga is asynchronous. Repeat the relevant GET until its expected state appears before moving on.

Run every command from the repository root. Start the stack with the debug override so Prometheus (9090) and Kafka (9094) are reachable from the host:

```sh
cp .env.example .env            # once; never commit .env
docker compose -f docker-compose.yml -f infra/compose.debug.yml up --build -d --wait
docker compose ps               # every service "healthy"
```

## Observability

### 1. Liveness and readiness probes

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

### 2. Prometheus scrapes all 6 targets

Open <http://localhost:9090/targets>, or:

```sh
curl -s 'http://localhost:9090/api/v1/targets?state=active' \
  | python3 -c "import json,sys;[print(t['labels']['instance'],t['health']) for t in json.load(sys.stdin)['data']['activeTargets']]"
```

Expected: `gateway:8080`, `identity-service:8080`, `catalog-service:8080`, `booking-service:8080`, `payment-service:8080` and `localhost:9090` (Prometheus itself), all `up`.

### 3. Business metrics

Query in the Prometheus UI (Graph tab):

| Query | Expected |
| --- | --- |
| `payments_processed_total` | 3 series, `result` = succeeded, failed, refunded; `application="payment-service"`; 0 before the first payment |
| `sum by (result) (increase(payments_processed_total[5m]))` | payments per result in the last 5 minutes |
| `users_registered_total` | `application="identity-service"` |
| `seats_held_total`, `bookings_total` | catalog and booking |
| `count by (application) (jvm_info)` | one series per service: every meter carries the `application` tag |

The live Booking counter is exported as `bookings_total`. The contract currently lists `bookings_created_total`. Booking and Quality can reconcile the metric name before release.

### 4. Follow one request by its correlation id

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

Expected: JSON (ECS) log lines such as `"message":"GET /api/v1/payments -> 200","correlationId":"demo-..."` in identity-service and payment-service. Without the header, the gateway creates an id and returns it in `X-Correlation-Id`.

Through the booking flow (`POST /api/v1/bookings`) the same id also reaches catalog (REST quote call, forwarded by the RestClient interceptor) and payment (Kafka header `X-Correlation-Id`).

Use the booking scenario after the Catalog saga handlers are available in the running build.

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

```sh
docker compose -f docker-compose.yml -f infra/compose.debug.yml down   # stop; add -v to also drop the volumes
```
