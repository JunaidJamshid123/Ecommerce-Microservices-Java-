# notification-service API

notification-service sends customers an **email** when something happens to their account, orders or payments. It doesn't get called by the other services: user-, order- and payment-service publish **domain events** to RabbitMQ (through a transactional outbox), and notification-service consumes them, renders a plain-text email, sends it over SMTP and keeps a log in its own PostgreSQL database. In Docker the emails go to **Mailpit**, a fake SMTP server with an inbox UI, so nothing leaves your machine. Errors use the same RFC 9457 problem format as the other services (see the [API conventions](README.md)).

| Area | Base path | Access | Through the gateway? |
|---|---|---|---|
| My notifications | `/api/notifications` | any signed-in user (own notifications only) | yes |
| Notification administration | `/api/admin/notifications` | `ROLE_ADMIN` or `ROLE_MANAGER` | yes |

The API is read-only: notifications are created only from events.

Swagger UI: http://localhost:8080/swagger-ui.html (pick **notification-service**) or http://localhost:8086/swagger-ui.html.

## How an event becomes an email

```
user-service / order-service / payment-service
  ├─ business change + INSERT outbox_events row         (same database transaction: no event without the change, no change without the event)
  └─ OutboxPublisher, every 1 s                         (SELECT … FOR UPDATE SKIP LOCKED, oldest first, 50 at a time)
       └─ publish to topic exchange shopsphere.events, routing key e.g. order.placed, wait for the broker's confirm
            ├─ no queue bound for the key ──▶ alternate exchange ──▶ queue shopsphere.events.unrouted (kept, not dropped)
            └─ queue notification.events (bound to order.#, payment.#, user.#)
                 └─ NotificationListener
                      ├─ eventId already SENT or SKIPPED ──▶ ignored (duplicate)
                      ├─ no template, or no recipient  ──▶ SKIPPED
                      ├─ email sent over SMTP           ──▶ SENT
                      └─ failure ──▶ rejected ──▶ notification.events.retry (waits 10 s) ──▶ back to notification.events
                                     after 3 retries ──▶ notification.events.dlq (+ header x-failure-reason), row FAILED
```

- **Publishing is at least once.** A row is marked published only after RabbitMQ confirms it. If RabbitMQ is down the events wait in the outbox and go out when it's back; the publishing services stay healthy meanwhile (their RabbitMQ health check is turned off). Published rows are deleted after 7 days.
- **Order is per service.** Each publisher sends its events oldest first, and stops a batch at the first broker failure so a later event never overtakes an earlier one.

## Event catalog

Every event is a JSON envelope:

```json
{ "eventId": "3f1c…", "eventType": "OrderPlaced", "occurredAt": "2026-12-24T10:00:00Z",
  "source": "order-service", "userId": "2e56df77-…", "email": "ann@example.com",
  "data": { "orderId": "0d6a3c55-…", "orderNumber": "SS-20261224-7KQ2MX", "status": "PENDING",
            "totalAmount": 999.98, "currency": "USD", "itemCount": 2, "expiresAt": "…",
            "items": [ { "productId": "6b17…", "productName": "Phone X", "quantity": 2, "unitPrice": 499.99, "lineTotal": 999.98 } ] } }
```

The RabbitMQ message also carries `message_id` = `eventId`, `type` = `eventType` and `app_id` = the publishing service.

| Event type | Routing key | Published by | When | Email subject |
|---|---|---|---|---|
| `UserRegistered` | `user.registered` | user-service | `POST /api/auth/register` (not for the admin created at startup) | Welcome to ShopSphere, {firstName}! |
| `OrderPlaced` | `order.placed` | order-service | checkout | We received your order {orderNumber} |
| `OrderCancelled` | `order.cancelled` | order-service | customer or admin cancels | Your order {orderNumber} was cancelled |
| `OrderExpired` | `order.expired` | order-service | expiry job (not paid in time) | Your order {orderNumber} expired |
| `OrderShipped` | `order.shipped` | order-service | admin sets SHIPPED | Your order {orderNumber} is on its way |
| `OrderDelivered` | `order.delivered` | order-service | admin sets DELIVERED | Your order {orderNumber} was delivered |
| `PaymentSucceeded` | `payment.succeeded` | payment-service | card charged | Payment received for order {orderNumber} |
| `PaymentFailed` | `payment.failed` | payment-service | card declined, or a payment stuck in PROCESSING timed out | Payment failed for order {orderNumber} |
| `PaymentRefunded` | `payment.refunded` | payment-service | admin refund, or the automatic refund when the order expired meanwhile | Refund issued for order {orderNumber} |

Order CONFIRMED and REFUNDED produce no order event: the customer already gets the `PaymentSucceeded` and `PaymentRefunded` emails. The templates are in `service/EmailComposer.java`; the sender is `ShopSphere <no-reply@shopsphere.local>`.

`data` per publisher:
- **user-service:** `firstName`, `lastName`.
- **order-service:** `orderId`, `orderNumber`, `status`, `totalAmount`, `currency`, `itemCount`; plus `items` and `expiresAt` on `OrderPlaced`, and `note` (the history note, e.g. "Tracking TRK-123") on the status events.
- **payment-service:** `paymentId`, `orderId`, `orderNumber`, `amount`, `currency`, `cardBrand`, `cardLast4`, `status`; plus `failureReason` on `PaymentFailed`, and `refundReason`, `refundedBy` on `PaymentRefunded`.

## Retries and the dead-letter queue

| Queue | Purpose |
|---|---|
| `notification.events` | Main queue. A failed message is rejected without requeue, so RabbitMQ dead-letters it to the retry queue |
| `notification.events.retry` | No consumer. Messages wait `notification.retry-delay` (message TTL, default 10 s), then RabbitMQ dead-letters them back to the main queue |
| `notification.events.dlq` | Messages that failed the first try and all `notification.max-retries` (default 3) retries, with an `x-failure-reason` header. Nothing consumes it; inspect it in the RabbitMQ UI |
| `shopsphere.events.unrouted` | Events no queue was bound for (e.g. published before notification-service ever started and declared its queue) |

- The attempt number comes from RabbitMQ's `x-death` header, so it survives restarts. A notification that succeeds on a retry is SENT with `attempts` > 1.
- After the last retry fails, the message is copied to the DLQ and a **FAILED** row is stored with the error, so admins can find it with `?status=FAILED`.
- **Unreadable messages** (invalid JSON, or no `eventId`/`eventType`) go straight to the DLQ without retries and without a row.
- To retry a dead-lettered event after fixing the cause, publish its payload to `notification.events` again (RabbitMQ UI → the DLQ → *Get messages*, then *Publish message* on the main queue). FAILED rows are processed again; SENT and SKIPPED ones are not.

## Idempotency

Delivery is at least once, so the same event can arrive twice (a publisher crash after the broker confirmed but before the row was marked, a consumer crash before the ack). `notifications.event_id` is **unique**: an event that is already SENT or SKIPPED is acknowledged and ignored, so a customer never gets the same email twice.

| Status | Meaning |
|---|---|
| SENT | The email was handed to the SMTP server; `sentAt` and `attempts` are set |
| SKIPPED | Nothing to send: no template for the event type, or the event has no email address. `error` says which |
| FAILED | Every attempt failed; `error` holds the last error. The message is in the DLQ |

## Configuration

| Setting | Env variable | Default | Notes |
|---|---|---|---|
| `server.port` | | `8086` | |
| `spring.datasource.url` | `DB_URL` | `jdbc:postgresql://localhost:5435/shopsphere_notifications` | Docker: `notification-db`, host port **5435** |
| `spring.datasource.username` / `password` | `DB_USERNAME`, `DB_PASSWORD` | none, required | Docker: `NOTIFICATION_DB_USERNAME` / `NOTIFICATION_DB_PASSWORD` from `docker/.env` |
| `spring.rabbitmq.*` | `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | `localhost`, `5672`, `guest`, `guest` | Same broker and user as the publishers |
| `spring.mail.host` / `port` | `MAIL_HOST`, `MAIL_PORT` | `localhost`, `1025` | Docker: `mailpit:1025` |
| `security.jwt.secret` | `JWT_SECRET` | none, required | Same value as user-service and the gateway |
| `notification.max-retries` | | `3` | Retries after the first attempt |
| `notification.retry-delay` | | `10s` | TTL of the retry queue. The queue is declared with it, so changing it later means deleting `notification.events.retry` first |
| `notification.mail-from` | | `ShopSphere <no-reply@shopsphere.local>` | |
| `API_DOCS_ENABLED`, `OTLP_ENDPOINT`, `TRACING_SAMPLING_PROBABILITY`, `EUREKA_URL`, `CONFIG_SERVER_URL` | | as in the other services | |

The publishers (user-, order-, payment-service) need the `RABBITMQ_*` variables too; `outbox.publisher.enabled` (default `true`) and `outbox.publisher.interval-ms` (default `1000`) control their outbox publisher.

## My notifications (`/api/notifications`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/notifications?page=0&size=20` | none | 200 page of my notifications, newest first |
| GET | `/api/notifications/{notificationId}` | none | 200; **404** for someone else's notification |

"Mine" means the event's `userId` equals the `sub` (user id) of the access token.

```json
{ "id": "a7c2…", "eventId": "3f1c…", "eventType": "OrderPlaced", "source": "order-service",
  "userId": "2e56df77-…", "channel": "EMAIL", "recipient": "ann@example.com",
  "subject": "We received your order SS-20261224-7KQ2MX",
  "body": "Thanks for your order SS-20261224-7KQ2MX.\n\n- 2 x Phone X @ 499.99 = 999.98\n\nTotal: 999.98 USD\n\n…",
  "status": "SENT", "error": null, "attempts": 1,
  "occurredAt": "2026-12-24T10:00:00Z", "createdAt": "2026-12-24T10:00:01Z", "sentAt": "2026-12-24T10:00:01Z" }
```

## Notification administration (`/api/admin/notifications`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/admin/notifications?status=FAILED&eventType=OrderPlaced&userId=&page=0&size=20` | none | 200 page, newest first; all filters optional. `status` is `SENT`, `SKIPPED` or `FAILED` |
| GET | `/api/admin/notifications/{notificationId}` | none | 200 |

`size` is 1–100 on both list endpoints.

## Error summary

| Status | When |
|---|---|
| 400 | Invalid `status` value, `page` below 0, `size` outside 1–100, or a malformed id |
| 401 | Missing or invalid token |
| 403 | Customer on `/api/admin/notifications` |
| 404 | Notification not found, or not yours |

## Watching it work

| Tool | URL | What to look at |
|---|---|---|
| **Mailpit** (emails) | http://localhost:8025 | Every email notification-service sends, with subject, recipient and body. Nothing is delivered to real addresses |
| **RabbitMQ management UI** | http://localhost:15672 (log in with `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` from `docker/.env`) | **Exchanges → `shopsphere.events`**: bindings and publish rates. **Queues**: `notification.events` (normally empty, messages are consumed at once), `notification.events.retry` (messages waiting for a retry), `notification.events.dlq` (given up; *Get messages* shows the `x-failure-reason` header), `shopsphere.events.unrouted` |
| **Grafana / Tempo** | http://localhost:3000 | One trace per business request, including its emails (below) |

Both UIs and the AMQP port 5672 are bound to `127.0.0.1` only.

To see a retry: `docker compose stop mailpit`, check out an order, watch the message move between `notification.events` and `notification.events.retry` every 10 seconds, then `docker compose start mailpit` before the fourth attempt and the email arrives with `attempts` > 1. Leave Mailpit stopped longer and the message lands in the DLQ with a FAILED row.

## Tracing

The outbox stores the W3C `traceparent` of the request that wrote the event, and the publisher continues that trace. The listener and the mail sender are instrumented too, so **one trace** covers the whole chain, e.g. for checkout:

```
api-gateway → order-service  POST /api/orders/checkout            (user-, product-, inventory-service calls)
              order-service  outbox publish OrderPlaced            (about 1 s later, by the publisher)
              notification-service  notification.events receive
              notification-service  send email OrderPlaced
```

Search Tempo for `{ resource.service.name = "notification-service" }`, or paste the checkout response's `X-Trace-Id`. Log lines of the listener ("Sent OrderPlaced email for event …", "… failed (attempt 2), retrying in PT10S") carry the same trace id in Loki.

## Postman requests (copy and paste)

In Postman, click **Import** and paste any command below; it becomes a request. Rename it to the title shown.

Use the same environment as the [order-service requests](order-service.md#postman-requests-copy-and-paste), plus:

| Variable | Value |
|---|---|
| `notificationId` | an `id` returned by **NOTIF1** |
| `userId` | a customer's user id (for **NOTIF6**) |

Do something that produces an event first (register, check out, pay), then wait a second or two for the outbox publisher.

### My notifications

#### NOTIF1. List my notifications

```bash
curl -X GET "{{baseUrl}}/api/notifications?page=0&size=20" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### NOTIF2. Get my notification

```bash
curl -X GET "{{baseUrl}}/api/notifications/{{notificationId}}" \
  -H "Authorization: Bearer {{accessToken}}"
```

### Administration (ADMIN or MANAGER)

#### NOTIF3. List all notifications

```bash
curl -X GET "{{baseUrl}}/api/admin/notifications?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### NOTIF4. List failed notifications

```bash
curl -X GET "{{baseUrl}}/api/admin/notifications?status=FAILED" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### NOTIF5. List one event type

```bash
curl -X GET "{{baseUrl}}/api/admin/notifications?eventType=PaymentRefunded" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### NOTIF6. List one customer's notifications

```bash
curl -X GET "{{baseUrl}}/api/admin/notifications?userId={{userId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### NOTIF7. Get any notification

```bash
curl -X GET "{{baseUrl}}/api/admin/notifications/{{notificationId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```
