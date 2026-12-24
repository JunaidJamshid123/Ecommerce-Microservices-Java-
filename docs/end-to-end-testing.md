# End-to-end testing guide

A walkthrough of everything implemented so far, from a clean database through sign-up, catalog, stock, cart, orders, payments and email notifications to rate limiting. After each step it says **where the data landed**, **which emails arrive** and **what to look at in Grafana**.

## 0. Before you start

| Tool | URL | Use |
|---|---|---|
| API Gateway | `http://localhost:8080` | All API calls go here. The `/internal` reservation API isn't reachable through it (step 11) |
| Swagger UI | http://localhost:8080/swagger-ui.html | Click-through alternative to curl; pick a service in the top-right dropdown |
| Grafana | http://localhost:3000 | Traces (Tempo), logs (Loki), metrics (Prometheus) |
| Mailpit | http://localhost:8025 | Inbox with every email notification-service sends (nothing reaches real addresses) |
| RabbitMQ management UI | http://localhost:15672 | Exchange `shopsphere.events` and the `notification.events*` queues; log in with `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` from `docker/.env` |
| Postman | | Paste any curl below via **Import** (see the Postman sections of the [API docs](api-documentation/README.md)) |

**Reset to a clean state.** This deletes all users, products, stock, carts, orders, payments, notifications, queued events, emails, traces and logs:
```bash
cd docker
docker compose down -v      # remove containers and all data volumes
docker compose up -d        # ~30 s until everything is up
```
After a reset the databases contain only the **3 roles** and the **admin account** from `ADMIN_EMAIL` / `ADMIN_PASSWORD` in `docker/.env`.

The commands below are for Git Bash. Copy each value printed in a response (token, id) into the variable named in the step.
```bash
G=http://localhost:8080
```

## The trace id, the key to observability

Every response from the gateway has an **`X-Trace-Id`** header, and every error body has a **`traceId`** field. Use `curl -i` to see headers (or the Headers tab in Postman).

To find a request in Grafana:
1. Go to **Explore → Tempo → Query type: Search**, or paste the id into the **TraceQL** box.
2. Open the trace. It shows every hop the request took: gateway → service → other service, with timings.
3. Click a span → **Logs for this span** to jump to the log lines of that request in Loki.

---

## 1. Register a customer

```bash
curl -i -X POST $G/api/auth/register -H "Content-Type: application/json" \
  -d '{"firstName":"Ann","lastName":"Lee","email":"ann@example.com","password":"Password1","phoneNumber":"+1 555 0100"}'
```
- **Expect:** `201` with `accessToken`, `refreshToken` and `user` (`roles: ["ROLE_CUSTOMER"]`). Copy them into `CT` (customer token) and `CR` (refresh token), and the user's `id` into `CUSTOMER_ID`.
- **Try:** the same request again → `409` (email taken). A weak password (`"abc"`) → `400` with an `errors` map.
- **Data:** PostgreSQL `users` row (BCrypt password hash, not the password), a `user_roles` row, and an `outbox_events` row (`UserRegistered`) whose `published_at` is filled in about a second later.
- **Email:** Mailpit shows **"Welcome to ShopSphere, Ann!"** to `ann@example.com`. The 409 retry sends nothing.
- **Grafana:** Tempo → service `api-gateway` → the `POST /api/auth/register` trace includes user-service's spans, then `outbox publish UserRegistered` and notification-service's `send email UserRegistered`.

## 2. Log in

```bash
curl -i -X POST $G/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"ann@example.com","password":"Password1"}'
```
- **Expect:** `200` with new tokens (`CT` = `accessToken`). A wrong password → `401` "Invalid email or password."
- **Data:** none. Login is stateless.

## 3. Profile and addresses (customer)

```bash
curl -i $G/api/users/me -H "Authorization: Bearer $CT"

curl -i -X POST $G/api/addresses -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d '{"addressLine":"1 Main St","city":"Springfield","country":"US","postalCode":"12345","addressType":"HOME"}'

curl -i -X POST $G/api/addresses -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d '{"addressLine":"9 Office Rd","city":"Springfield","country":"US","addressType":"WORK","defaultAddress":true}'

curl -i $G/api/addresses -H "Authorization: Bearer $CT"
```
- **Expect:** the first address became the default; the second took over the default flag. The list shows the default first.
- **Try:** with no token → `401` from the gateway (the body has a `traceId`).
- **Data:** PostgreSQL `user_addresses` (2 rows, exactly one with `is_default = true`).

## 4. Customer is blocked from admin APIs

```bash
curl -i $G/api/admin/users -H "Authorization: Bearer $CT"
```
- **Expect:** `403`. The gateway rejects it before any service is called.
- **Grafana:** this trace has **only `api-gateway` spans**. Compare it with step 3's traces, which continue into user-service.

## 5. Admin login

```bash
curl -i -X POST $G/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"<ADMIN_EMAIL from docker/.env>","password":"<ADMIN_PASSWORD>"}'
```
Copy the `accessToken` into `AT`.

```bash
curl -i "$G/api/admin/users?page=0&size=20" -H "Authorization: Bearer $AT"     # admin + Ann
```

## 6. Build the catalog (admin)

```bash
curl -i -X POST $G/api/admin/categories -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d '{"name":"Electronics"}'                                   # → id into CAT
curl -i -X POST $G/api/admin/categories -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d "{\"name\":\"Laptops\",\"parentId\":\"$CAT\"}"              # → id into SUB

curl -i -X POST $G/api/admin/products -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d "{\"sku\":\"LAP-X1\",\"name\":\"Acme Book 14\",\"brand\":\"Acme\",\"categoryId\":\"$SUB\",\"price\":999.99,\"tags\":[\"laptop\"],\"attributes\":{\"RAM\":\"16 GB\"}}"
# → id into PID, slug is "acme-book-14", status is DRAFT
```
- **Try:** creating the same SKU again → `409`.
- **Data:** MongoDB `categories` (2 documents, Laptops has `parentId`) and `products` (1 document, price stored as Decimal128).

## 7. Publish and browse (public, no token)

```bash
curl -i $G/api/products/$PID                                    # 404: still DRAFT, hidden from the public

curl -i -X PATCH $G/api/admin/products/$PID/status -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"status":"ACTIVE"}'

curl -i "$G/api/products?q=acme&minPrice=500&sort=PRICE_ASC"    # found
curl -i "$G/api/products?categoryId=$CAT"                       # found via the subcategory
curl -i $G/api/products/slug/acme-book-14
curl -i $G/api/categories                                       # tree: Electronics → Laptops
```

## 8. Create stock: the first service-to-service call

```bash
curl -i -X POST $G/api/admin/inventory -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d "{\"productId\":\"$PID\",\"initialQuantity\":20,\"lowStockThreshold\":5}"
```
- **Expect:** `201` with `sku: "LAP-X1"`. inventory-service fetched the SKU from product-service.
- **Grafana (the best trace to look at):** paste this response's `X-Trace-Id` into Tempo. One trace covers:
  ```
  api-gateway → (Redis rate-limit check) → inventory-service → http get → product-service
  ```
  You can see how long the product-service call took inside the inventory request.
- **Data:** MySQL `inventory_items` (on hand 20) and `stock_movements` (one `INITIAL` row with `performed_by` = the admin's id).
- **Try:** stop product-service (`docker compose stop product-service`) and create stock for another product → `503`. The trace shows the failed call in red. Start it again afterwards (`docker compose start product-service`).

## 9. Public availability

```bash
curl -i $G/api/inventory/products/$PID                          # {"quantityAvailable":20,"inStock":true}
curl -i "$G/api/inventory/availability?productIds=$PID,unknown-id"
```

## 10. Stock management (admin)

```bash
curl -i -X POST $G/api/admin/inventory/$PID/restock -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"quantity":10,"reason":"Delivery #42"}'          # 30
curl -i -X POST $G/api/admin/inventory/$PID/adjust -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"delta":-2,"reason":"Damaged"}'                  # 28
curl -i "$G/api/admin/inventory/$PID/movements" -H "Authorization: Bearer $AT"              # INITIAL, RESTOCK, ADJUSTMENT
```

## 11. Cart, checkout and the order lifecycle

order-service calls three other services at checkout: user-service for the address, product-service for current prices and inventory-service to reserve the stock. Ann's token expires after 15 minutes; if you get `401`, log in again (step 2) and update `CT`.

**Pick an address.** Use one of Ann's addresses from step 3:
```bash
curl -s $G/api/addresses -H "Authorization: Bearer $CT"                                   # → an id into ADDR
```

**First order: check out, then cancel.**
```bash
curl -i -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d '{"quantity":2}'                                                                      # cart: 2 × Acme Book 14
curl -i $G/api/cart -H "Authorization: Bearer $CT"

curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}"                                                           # 201 PENDING → id into O1
curl -i $G/api/cart -H "Authorization: Bearer $CT"                                        # empty again

curl -i "$G/api/admin/inventory/reservations/$O1" -H "Authorization: Bearer $AT"         # RESERVED, reservedBy "order-service"
curl -i $G/api/inventory/products/$PID                                                    # available 28 → 26

curl -i -X POST $G/api/orders/$O1/cancel -H "Authorization: Bearer $CT"                   # CANCELLED
curl -i $G/api/inventory/products/$PID                                                    # available 28 again
```
- **Expect:** the order has an `orderNumber` like `SS-20261224-7KQ2MX`, the current product price, a copy of the address, `expiresAt` 14 minutes ahead and a history row. Its `id` is the reservation's `orderId` in inventory-service.
- **Try:** cancelling `O1` again → `409` (only PENDING orders). Ann asking for an order that isn't hers gets `404`.

**Second order: confirm, ship, deliver (admin).** Normally an order is confirmed by paying for it (step 12). Here the admin's "CONFIRMED" PATCH is used, the manual override for payments made outside the system (e.g. bank transfer).
```bash
curl -s -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" -d '{"quantity":3}'
curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}"                                                           # → id into O2

curl -i "$G/api/admin/orders?status=PENDING" -H "Authorization: Bearer $AT"
curl -i -X PATCH $G/api/admin/orders/$O2/status -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d '{"status":"CONFIRMED","note":"Paid"}'                                                # inventory confirm: on hand 28 → 25
curl -i -X PATCH $G/api/admin/orders/$O2/status -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d '{"status":"SHIPPED","note":"Tracking TRK-123"}'
curl -i -X PATCH $G/api/admin/orders/$O2/status -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d '{"status":"DELIVERED"}'

curl -i $G/api/orders/$O2 -H "Authorization: Bearer $CT"                                  # DELIVERED, 4 history rows
curl -i "$G/api/admin/inventory/$PID/movements" -H "Authorization: Bearer $AT"            # ... RESERVED, RELEASED, RESERVED, SOLD
```
- **Try:** `DELIVERED` → `PENDING` → `409` (not an allowed transition). Ann on `$G/api/admin/orders` → `403` from the gateway.
- **Emails so far** (Mailpit): "We received your order …" for `O1` and `O2`, "Your order … was cancelled" for `O1`, then "… is on its way" (with the note "Tracking TRK-123") and "… was delivered" for `O2`. The manual CONFIRMED sends no email.

**Not enough stock.**
```bash
curl -s -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" -d '{"quantity":30}'
curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}"           # 409, "unavailable": [{"productId": ..., "requested": 30, "available": 25}]
curl -i $G/api/cart -H "Authorization: Bearer $CT"                                        # cart kept, no order created
curl -i -X DELETE $G/api/cart -H "Authorization: Bearer $CT"                              # 204
```

**The `/internal` API is closed to users.** order-service reserves stock with its own **service token** ([security](architecture/security.md#service-to-service-tokens)). A user token, even the admin's, is refused when you call inventory-service directly:
```bash
curl -i -X POST http://localhost:8084/internal/inventory/reservations -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d "{\"orderId\":\"manual-1\",\"items\":[{\"productId\":\"$PID\",\"quantity\":1}]}"   # 401
curl -i $G/internal/inventory/reservations                                                # 404: the gateway never exposes /internal
```
To call `/internal` by hand anyway, mint a service token with the script in the [inventory-service docs](api-documentation/inventory-service.md#reservations-for-services-direct-to-port-8084-service-token).

- **Automatic expiry:** check out and leave the order alone. Within a minute after its 14 minutes are up, order-service marks it `EXPIRED` and releases the stock. In Tempo, search for `order-service` traces named `task orderExpiryScheduler.expireOrders`; one appears every minute (inventory-service's own `task reservationExpiryScheduler.expireReservations` is the 15-minute safety net).
- **Data:** PostgreSQL `shopsphere_orders` (`order-db`): `orders` (status per order), `order_items`, `order_status_history`, and `carts`/`cart_items`. MySQL `stock_reservations` (one per order, `order_id` = the order's UUID), `stock_reservation_items`, and `stock_movements` (`RESERVED`, `RELEASED`, `SOLD` rows with `reference_id` = the order id).
- **Grafana (the second-best trace):** paste the checkout response's `X-Trace-Id` into Tempo. One trace covers:
  ```
  api-gateway → order-service → user-service     (GET /api/addresses/{id})
                              → product-service  (GET /api/products/{id})
                              → inventory-service (POST /internal/inventory/reservations)
  ```
  In the 409 checkout trace, the inventory-service call ends with 409 and the request stops there. The successful checkout trace continues with `outbox publish OrderPlaced` → `notification.events receive` → `send email OrderPlaced` (step 13).

## 12. Paying for an order (payment-service)

payment-service charges a simulated card and tells order-service, which confirms the order and the stock. Every payment needs an **`Idempotency-Key`** header; use a new value for each new attempt. Test cards are listed in [payment-service.md](api-documentation/payment-service.md#test-cards). Stock at this point: 25 on hand, 25 available.

**Third order: pay, replay, refund.**
```bash
curl -s -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" -d '{"quantity":1}'
curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}"                                                           # PENDING → id into O3

curl -i -X POST $G/api/payments -H "Authorization: Bearer $CT" -H "Idempotency-Key: pay-o3-1" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O3\",\"card\":{\"number\":\"4242424242424242\",\"expiryMonth\":12,\"expiryYear\":2030,\"cvc\":\"123\"}}"
                                                                                           # 201 SUCCEEDED, orderConfirmed true → id into PAY3
curl -i $G/api/orders/$O3 -H "Authorization: Bearer $CT"                                  # CONFIRMED, changedBy "payment-service"
curl -i "$G/api/admin/inventory/$PID" -H "Authorization: Bearer $AT"                      # on hand 25 → 24

# same request, same key again (e.g. after a timeout): no second charge
curl -i -X POST $G/api/payments -H "Authorization: Bearer $CT" -H "Idempotency-Key: pay-o3-1" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O3\",\"card\":{\"number\":\"4242424242424242\",\"expiryMonth\":12,\"expiryYear\":2030,\"cvc\":\"123\"}}"
                                                                                           # 200, same payment id

curl -i -X POST $G/api/admin/payments/$PAY3/refund -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"reason":"Customer changed their mind"}'       # 200 REFUNDED
curl -i $G/api/orders/$O3 -H "Authorization: Bearer $CT"                                  # REFUNDED
curl -i "$G/api/admin/inventory/$PID/movements" -H "Authorization: Bearer $AT"            # ... SOLD, RETURNED (+1, "Order refunded"); on hand 25 again
```
- **Expect:** the response shows only `cardBrand` `VISA` and `cardLast4` `4242`, never the number. The amount is the order's total; it isn't sent by the client.
- **Try:** a new key for `O3` while it's paid → `409` (one live payment per order). Key `pay-o3-1` with another order id → `409`. A Luhn-invalid number such as `4242424242424241` → `400`.

**Fourth order: declined card, retry, then refund after shipping.**
```bash
curl -s -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" -d '{"quantity":1}'
curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}"                                                           # → id into O4

curl -i -X POST $G/api/payments -H "Authorization: Bearer $CT" -H "Idempotency-Key: pay-o4-1" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O4\",\"card\":{\"number\":\"4000000000000002\",\"expiryMonth\":12,\"expiryYear\":2030,\"cvc\":\"123\"}}"
                                                                                           # 201 FAILED, "Card declined"; order still PENDING
curl -i -X POST $G/api/payments -H "Authorization: Bearer $CT" -H "Idempotency-Key: pay-o4-2" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O4\",\"card\":{\"number\":\"4242424242424242\",\"expiryMonth\":12,\"expiryYear\":2030,\"cvc\":\"123\"}}"
                                                                                           # 201 SUCCEEDED → id into PAY4
curl -i -X PATCH $G/api/admin/orders/$O4/status -H "Authorization: Bearer $AT" -H "Content-Type: application/json" \
  -d '{"status":"SHIPPED","note":"Tracking TRK-456"}'
curl -i -X POST $G/api/admin/payments/$PAY4/refund -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"reason":"Too late"}'                          # 409: order already shipped, nothing refunded

curl -i "$G/api/payments?orderId=$O4" -H "Authorization: Bearer $CT"                      # FAILED and SUCCEEDED attempts
curl -i "$G/api/admin/payments?status=FAILED" -H "Authorization: Bearer $AT"
```
- **Emails** (Mailpit): for `O3` "We received your order", "Payment received for order …" (VISA ending in 4242) and "Refund issued for order …" (with the reason); for `O4` "We received your order", "Payment failed for order …: Card declined.", "Payment received" and "… is on its way". The refused refund sends nothing.
- **Try:** Ann on `$G/api/admin/payments` → `403` from the gateway. order-service's `/internal/orders` API answers `401` to Ann's or the admin's token on port 8083, and `404` through the gateway.
- **Data:** PostgreSQL `shopsphere_payments` (`payment-db`): `payments`, one row per attempt (`status`, `card_brand`, `card_last4`, `order_confirmed`, `refunded_by`, `user_email`; no card number), and `outbox_events` (`PaymentSucceeded`, `PaymentFailed`, `PaymentRefunded`). `order_status_history` in `shopsphere_orders` shows `Paid (payment …)` and `Refunded (payment …)` by `payment-service`. MySQL `stock_reservations.status` is `RETURNED` for `O3`.
- **Grafana:** paste the first payment's `X-Trace-Id` into Tempo. One trace covers:
  ```
  api-gateway → payment-service → order-service  (GET /internal/orders/{id})
                                → order-service  (POST /internal/orders/{id}/payment-succeeded) → inventory-service (POST …/{id}/confirm)
  ```
  The refund trace shows `POST /internal/orders/{id}/refund` → `POST /internal/inventory/reservations/{id}/return`. The reconciliation job appears as `payment-service` traces named `task paymentReconciliationScheduler.reconcile`, one every minute.

## 13. Notifications (notification-service)

user-, order- and payment-service write each event to their `outbox_events` table in the same transaction as the change; a publisher sends it to RabbitMQ about a second later, and notification-service emails the customer and logs it. Event list: [notification-service.md](api-documentation/notification-service.md#event-catalog).

```bash
curl -i "$G/api/notifications?page=0&size=20" -H "Authorization: Bearer $CT"   # Ann's 13 notifications, newest first → an id into NID
curl -i $G/api/notifications/$NID -H "Authorization: Bearer $CT"                # subject, body, status SENT, attempts 1
curl -i $G/api/notifications/$NID -H "Authorization: Bearer $AT"                # 404: not the admin's own notification

curl -i "$G/api/admin/notifications?userId=$CUSTOMER_ID" -H "Authorization: Bearer $AT"
curl -i "$G/api/admin/notifications?eventType=PaymentFailed" -H "Authorization: Bearer $AT"
curl -i "$G/api/admin/notifications?status=FAILED" -H "Authorization: Bearer $AT"   # empty so far
curl -i $G/api/admin/notifications -H "Authorization: Bearer $CT"                   # 403
```
- **Expect:** 13 notifications for Ann if you followed every step (1 welcome; 2 for `O1`; 3 for `O2`; 3 for `O3`; 4 for `O4`), plus "We received your order" and "Your order … expired" if you tried the automatic expiry. Mailpit shows the same emails.
- **RabbitMQ UI** (http://localhost:15672): **Exchanges → `shopsphere.events`** shows the bindings `order.#`, `payment.#`, `user.#` to `notification.events` and a publish rate spike for each step. **Queues**: `notification.events` is normally empty (consumed at once), `notification.events.retry` and `notification.events.dlq` are empty, and `shopsphere.events.unrouted` holds only events published before notification-service first started.
- **Retry and dead-letter queue:** stop the mail server, then check out a new order:
  ```bash
  docker compose stop mailpit
  curl -s -X PUT $G/api/cart/items/$PID -H "Authorization: Bearer $CT" -H "Content-Type: application/json" -d '{"quantity":1}'
  curl -i -X POST $G/api/orders/checkout -H "Authorization: Bearer $CT" -H "Content-Type: application/json" \
    -d "{\"addressId\":\"$ADDR\"}"                                                         # → id into O5
  ```
  In the RabbitMQ UI the message moves to `notification.events.retry`, comes back every 10 seconds, and after the first attempt plus 3 retries (about 30 seconds) lands in `notification.events.dlq`; *Get messages* there shows the `x-failure-reason` header. `$G/api/admin/notifications?status=FAILED` now lists it with `attempts` 4. Start Mailpit again with `docker compose start mailpit` (within the first 30 seconds instead, and the email arrives as SENT with `attempts` > 1). Cancel `O5` afterwards to release the stock.
- **Data:** PostgreSQL `shopsphere_notifications` (`notification-db`): `notifications`, one row per event (`event_id` unique, `status`, `recipient`, `subject`, `attempts`, `error`). Published `outbox_events` rows stay for 7 days in each publisher's database.
- **Grafana (the longest trace):** paste the checkout response's `X-Trace-Id` from step 11 or 12 into Tempo. After the checkout spans it continues:
  ```
  order-service         outbox publish OrderPlaced          (about 1 s after the request)
  notification-service  notification.events receive
  notification-service  send email OrderPlaced
  ```
  Or search `{ resource.service.name = "notification-service" }`. In Loki, `{service_name="notification-service"}` shows "Sent OrderPlaced email for event …" and, during the retry test, "failed (attempt 2), retrying in PT10S".

## 14. Roles and tokens

```bash
curl -i -X PUT $G/api/admin/users/$CUSTOMER_ID/roles -H "Authorization: Bearer $AT" \
  -H "Content-Type: application/json" -d '{"roles":["ROLE_CUSTOMER","ROLE_MANAGER"]}'
```
Log Ann in again: her new token can now use admin paths, but a manager **can't DELETE** (`403`).
```bash
curl -i -X DELETE $G/api/admin/products/$PID -H "Authorization: Bearer <Ann's new token>"   # 403
```
Refresh tokens:
```bash
curl -i -X POST $G/api/auth/refresh -H "Content-Type: application/json" -d "{\"refreshToken\":\"$CR\"}"
```

## 15. Rate limiting

```bash
for i in 1 2 3 4 5 6 7; do curl -s -o /dev/null -w "%{http_code} " -X POST $G/api/auth/login \
  -H "Content-Type: application/json" -d '{"email":"ann@example.com","password":"wrong1234"}'; done
# 401 401 401 401 401 429 429
```
- Responses carry the `X-RateLimit-Remaining`, `-Burst-Capacity` and `-Replenish-Rate` headers.
- Wait about a minute before logging in again. The login limit is 5 per minute per IP, and locally every client shares one IP.
- **Data:** Redis keys such as `request_rate_limiter.{user-auth.ip:172.x.x.x}.tokens` (see below).

---

## Where the data lives

All commands run inside the containers and read credentials from the containers' own environment, so you never type a password.

| Data | Database | Look at it |
|---|---|---|
| Users, roles, addresses | **PostgreSQL** `shopsphere_users` (`user-db`, port 5432) | `docker exec -it user-db sh -c 'psql -U "$POSTGRES_USER" -d shopsphere_users'` then `\dt`, `select id,email,enabled from users;`, `select * from user_roles;`, `select * from user_addresses;` |
| Categories, products | **MongoDB** `shopsphere_products` (`product-db`, port 27017) | `docker exec -it product-db sh -c 'mongosh -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin shopsphere_products'` then `db.products.find().pretty()`, `db.categories.find()` |
| Carts, orders, order history | **PostgreSQL** `shopsphere_orders` (`order-db`, port 5433) | `docker exec -it order-db sh -c 'psql -U "$POSTGRES_USER" -d shopsphere_orders'` then `\dt`, `select order_number,status,total_amount,expires_at from orders;`, `select * from order_status_history;`, `select * from cart_items;`, `select * from flyway_schema_history;` |
| Notifications | **PostgreSQL** `shopsphere_notifications` (`notification-db`, port 5435) | `docker exec -it notification-db sh -c 'psql -U "$POSTGRES_USER" -d shopsphere_notifications'` then `select event_type,status,recipient,subject,attempts,error from notifications order by created_at;` |
| Outbox (events waiting or sent) | `outbox_events` in `user-db`, `order-db` and `payment-db` | e.g. in `order-db`: `select event_type,routing_key,published_at,attempts,last_error from outbox_events order by created_at;` |
| Queued events | **RabbitMQ** (`rabbitmq`, ports 5672 / 15672) | Management UI http://localhost:15672, or `docker exec rabbitmq rabbitmqctl list_queues name messages` |
| Emails | **Mailpit** (`mailpit`, ports 8025 / 1025) | http://localhost:8025 (kept in memory; lost when the container is recreated) |
| Payments | **PostgreSQL** `shopsphere_payments` (`payment-db`, port 5434) | `docker exec -it payment-db sh -c 'psql -U "$POSTGRES_USER" -d shopsphere_payments'` then `\dt`, `select order_number,status,amount,card_brand,card_last4,order_confirmed,refunded_by from payments;`, `select * from flyway_schema_history;` |
| Stock, reservations, history | **MySQL** `shopsphere_inventory` (`inventory-db`, port 3306) | `docker exec -it inventory-db sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" shopsphere_inventory'` then `select * from inventory_items;`, `select * from stock_reservations;`, `select type,quantity,quantity_on_hand_after,reason,reference_id from stock_movements;`, `select * from flyway_schema_history;` |
| Rate-limit counters | **Redis** (`redis`, port 6379) | `docker exec -it redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli'` then `keys request_rate_limiter*`, `get <key>` |
| Traces, logs, metrics | **lgtm** (Tempo, Loki, Prometheus) | Grafana at http://localhost:3000 |

**GUI tools:** DBeaver, pgAdmin, MongoDB Compass or MySQL Workbench work too. Connect to `localhost` on the port above, with the credentials from `docker/.env` (for `order-db`, `ORDER_DB_USERNAME` / `ORDER_DB_PASSWORD` on port 5433; for `payment-db`, `PAYMENT_DB_USERNAME` / `PAYMENT_DB_PASSWORD` on port 5434; for `notification-db`, `NOTIFICATION_DB_USERNAME` / `NOTIFICATION_DB_PASSWORD` on port 5435).

---

## Observability: what to check in Grafana

Everything is under **Explore** (compass icon); pick the data source at the top.

### Traces (Tempo)
- **Search:** *Search* tab → **Service Name** `api-gateway` → *Run query*. You'll see one row per request; click one.
- **By id:** paste an `X-Trace-Id` or `traceId` into the TraceQL box.
- **What a trace shows:**
  - each service as its own colour;
  - Spring Security's filter chain;
  - the Redis `evalsha` (rate limiter);
  - the inventory → product HTTP call, order-service's calls to user-, product- and inventory-service at checkout, and payment-service → order-service → inventory-service when paying;
  - the events each request caused: `outbox publish …` → `notification.events receive` → `send email …`;
  - errors in red.
- **Useful TraceQL queries:**

  | Query | Finds |
  |---|---|
  | `{ resource.service.name = "product-service" }` | traces that reached product-service |
  | `{ status = error }` | failed requests |
  | `{ duration > 200ms }` | slow requests |
  | `{ resource.service.name = "order-service" }` | cart, checkout and order requests |
  | `{ resource.service.name = "payment-service" }` | payments and refunds (they continue into order- and inventory-service) |
| `{ resource.service.name = "notification-service" }` | requests whose events were emailed, and the notification API |
| `{ name =~ "send email.*" }` | every email sent |
  | `{ resource.service.name =~ "inventory-service|order-service|payment-service" && name =~ "task.*" }` | background jobs (reservation and order expiry, payment reconciliation) |

### Logs (Loki)
Pick **Loki**, switch the query editor to **Code**, and try:

| Query | Shows |
|---|---|
| `{service_name="inventory-service"}` | all logs of one service |
| `{service_name=~"api-gateway\|user-service"}` | several services |
| `{level="WARN"}` or `{level="ERROR"}` | problems across the whole system |
| `{service_name=~".+"} \| trace_id="<trace id>"` | every log line of one request, across services |
| `{service_name="inventory-service"} \|= "Created inventory"` | text search |
| `{service_name="user-service"} \| json \| log_logger=~".*DataInitializer.*"` | parse the JSON and filter on any field |
| `{container="inventory-db"}` | database logs (also collected) |

Expand a Spring log line: next to `trace_id` there's a **Tempo** button that opens the full trace.

### Metrics (Prometheus)
Pick **Prometheus** and try:

| Query | Shows |
|---|---|
| `sum by (job) (rate(http_server_requests_milliseconds_count[1m]))` | requests per second per app |
| `sum by (job, status) (rate(http_server_requests_milliseconds_count{status=~"4..\|5.."}[5m]))` | error responses (401, 403, 409, 429, 503 …) |
| `sum by (routeId) (rate(spring_cloud_gateway_requests_milliseconds_count[1m]))` | traffic per gateway route |
| `histogram_quantile(0.95, sum by (le, job) (rate(http_server_requests_milliseconds_bucket[5m])))` | p95 latency per app (ms) |
| `jvm_memory_used_bytes`, `jvm_threads_live`, `hikaricp_connections_active` | JVM and database-pool health |

Metrics are exported every 30 seconds, so give them a moment. **Dashboards → JVM Overview (OpenTelemetry)** and **RED Metrics** are pre-installed.

### A good observability exercise
1. Do step 8 and copy the `X-Trace-Id`.
2. Tempo: open the trace and look at the product-service span inside inventory-service.
3. Click the inventory-service span → **Logs for this span** → you'll find "Created inventory for product …".
4. Loki: `{service_name=~".+"} | trace_id="<id>"` shows the same request from the log side.
5. Prometheus: the request shows up in `http_server_requests_milliseconds_count{job="inventory-service", uri="/api/admin/inventory"}`.
