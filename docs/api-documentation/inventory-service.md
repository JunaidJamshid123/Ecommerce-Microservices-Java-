# inventory-service API

inventory-service tracks stock per product and holds stock for orders through **reservations**. Errors use the same RFC 9457 problem format as the other services (see the [API conventions](README.md)).

| Area | Base path | Access | Reached through the gateway? |
|---|---|---|---|
| Public availability | `/api/inventory` | **Public** GET, no token | yes |
| Stock management | `/api/admin/inventory` | `ROLE_ADMIN` or `ROLE_MANAGER`; **DELETE is `ROLE_ADMIN` only** | yes |
| Reservation admin | `/api/admin/inventory/reservations` | `ROLE_ADMIN` or `ROLE_MANAGER` | yes |
| Reservations for services | `/internal/inventory/reservations` | **service token only** (`ROLE_SERVICE`, signed with `SERVICE_JWT_SECRET`); user tokens get 401 | **no**; order-service calls it through Eureka (`lb://inventory-service`) |

## Stock model

| Field | Meaning |
|---|---|
| `quantityOnHand` | Units physically in stock |
| `quantityReserved` | Units held for orders that aren't confirmed yet |
| `quantityAvailable` | `onHand − reserved`: what can still be sold |
| `lowStockThreshold` | `lowStock` is true when `quantityAvailable <= lowStockThreshold` |

The database enforces `0 <= reserved <= onHand` with CHECK constraints, in addition to the checks in the service.

## Public availability

| Method | Path | Response |
|---|---|---|
| GET | `/api/inventory/products/{productId}` | `{"productId":"…","quantityAvailable":6,"inStock":true}` |
| GET | `/api/inventory/availability?productIds=a,b,c` | List in request order; at most 100 ids |

A product without an inventory record is reported as out of stock (`0`, `false`), not as an error.

## Stock management (`/api/admin/inventory`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/admin/inventory?lowStock=false&page=0&size=20` | none | 200 + page, sorted by product id; `lowStock=true` shows only low-stock items |
| GET | `/api/admin/inventory/{productId}` | none | 200 `InventoryResponse` |
| POST | `/api/admin/inventory` | `{"productId":"…","initialQuantity":20,"lowStockThreshold":5}` | 201 |
| POST | `/api/admin/inventory/{productId}/restock` | `{"quantity":30,"reason":"Delivery #42"}` | 200 |
| POST | `/api/admin/inventory/{productId}/adjust` | `{"delta":-3,"reason":"Damaged"}` | 200 |
| PATCH | `/api/admin/inventory/{productId}/threshold` | `{"lowStockThreshold":10}` | 200 |
| GET | `/api/admin/inventory/{productId}/movements?page=0&size=20` | none | 200 + page of the stock history, newest first |
| DELETE | `/api/admin/inventory/{productId}` | none | 204 (**ADMIN**); 409 while units are reserved |

Rules:
- **Creating** a record calls **product-service** to check that the product exists and to copy its SKU. The product may be in any status, including DRAFT, so stock can be prepared before publishing.
  - **400:** the product doesn't exist.
  - **409:** inventory already exists for that product.
  - **503:** product-service is unreachable.
  - `lowStockThreshold` defaults to 5.
- **Restock:** `quantity` is 1 to 1,000,000; `reason` is optional.
- **Adjust:** `delta` is non-zero and may be negative; `reason` is **required**. The result may not leave fewer units on hand than are reserved (400).
- **History:** every change is recorded in the movement history (`InventoryResponse` example below).

```json
{ "productId": "6b17eedca71729a4a17e5a15", "sku": "E2E-INV-26308",
  "quantityOnHand": 35, "quantityReserved": 0, "quantityAvailable": 35,
  "lowStockThreshold": 5, "lowStock": false,
  "createdAt": "2026-12-08T11:50:02.123", "updatedAt": "2026-12-08T11:50:09.456" }
```

Movement history entry. `quantity` is a **signed** change:
- for `INITIAL`, `RESTOCK`, `ADJUSTMENT`, `SOLD` and `RETURNED`, it's the change to on-hand (`SOLD` is negative, `RETURNED` positive);
- for `RESERVED` and `RELEASED`, it's the change to reserved.

```json
{ "id": 4, "productId": "…", "type": "SOLD", "quantity": -15,
  "quantityOnHandAfter": 5, "quantityReservedAfter": 0,
  "reason": "Order confirmed", "referenceId": "order-123",
  "performedBy": "2e56df77-98e…", "createdAt": "…" }
```

## Reservations (for order-service): `/internal/inventory/reservations`

Only **service tokens** are accepted here: JWTs with `type: SERVICE` and role `ROLE_SERVICE`, signed with `SERVICE_JWT_SECRET`, a different key from the user `JWT_SECRET`. order-service mints one (5-minute lifetime) for each call. A user token, even an admin's, gets **401**. See [security](../architecture/security.md#service-to-service-tokens).

```
place order ──▶ POST /internal/inventory/reservations        (RESERVED; stock held)
payment ok  ──▶ POST /internal/inventory/reservations/{orderId}/confirm   (CONFIRMED; stock leaves on-hand)
cancel/fail ──▶ POST /internal/inventory/reservations/{orderId}/release   (RELEASED; stock available again)
no decision within 15 min ──▶ automatic                       (EXPIRED; stock available again)
refund      ──▶ POST /internal/inventory/reservations/{orderId}/return    (RETURNED; units back on hand)
```

| Method | Path | Body | Success |
|---|---|---|---|
| POST | `/internal/inventory/reservations` | `{"orderId":"order-123","items":[{"productId":"p1","quantity":2},{"productId":"p2","quantity":1}]}` | **201** created, or **200** if the identical request was already applied |
| GET | `/internal/inventory/reservations/{orderId}` | none | 200 |
| POST | `/internal/inventory/reservations/{orderId}/confirm` | none | 200 |
| POST | `/internal/inventory/reservations/{orderId}/release` | none | 200 |
| POST | `/internal/inventory/reservations/{orderId}/return` | none | 200; only for a CONFIRMED reservation (the order was refunded before shipping) |

```json
{ "orderId": "order-123", "status": "RESERVED", "reservedBy": "order-service",
  "expiresAt": "2026-12-08T12:05:00", "items": [ {"productId":"p1","quantity":2}, {"productId":"p2","quantity":1} ],
  "createdAt": "…", "updatedAt": "…" }
```

How reservations behave:
- **All-or-nothing:** if any line lacks stock, **nothing** is reserved and you get **409** with the shortages:
  ```json
  { "status": 409, "detail": "Insufficient stock for 1 product(s).",
    "unavailable": [ { "productId": "p2", "requested": 10, "available": 5 } ] }
  ```
- **Idempotent:**
  - Repeating the same reserve request for the same order returns the existing reservation (200) and reserves nothing twice.
  - A *different* request for an order that already has a reservation gets **409**.
  - Repeating confirm on a CONFIRMED reservation, release on a RELEASED or EXPIRED one, or return on a RETURNED one, is a no-op (200).
- **Invalid transitions (409):** confirming a released, expired or returned reservation; releasing a confirmed or returned one; returning one that is RESERVED, RELEASED or EXPIRED.
- **Return:** CONFIRMED → RETURNED puts the units back on hand and records a `RETURNED` movement (+quantity, reason "Order refunded"). order-service calls it when payment-service refunds an order that hasn't shipped. Goods sent back after shipping are still handled by restocking.
- **Duplicate lines:** the same product in several lines is added up.
- **Limits:** up to 100 lines; quantity per line is 1–10,000.
- **No overselling:** inventory rows are locked (`SELECT … FOR UPDATE`) in product-id order. In tests, 20 concurrent reservations for 5 units produce exactly 5 successes.
- **Expiry:** a background job runs every 60 seconds and expires RESERVED reservations older than `inventory.reservation-ttl` (15 minutes).

## Reservation administration (`/api/admin/inventory/reservations`)

| Method | Path | Success |
|---|---|---|
| GET | `/api/admin/inventory/reservations?status=RESERVED&page=0&size=20` | 200 + page, newest first; `status` is optional (`RESERVED`, `CONFIRMED`, `RELEASED`, `EXPIRED`, `RETURNED`) |
| GET | `/api/admin/inventory/reservations/{orderId}` | 200 |
| POST | `/api/admin/inventory/reservations/{orderId}/release` | 200; manual release of a stuck order |

## Error summary

| Status | When |
|---|---|
| 400 | Validation failure (with an `errors` map); unknown product on create; adjustment below reserved; `delta` of 0 |
| 401 | Missing or invalid token on a protected endpoint; a user token on `/internal` (needs a service token) |
| 403 | Customer on an admin endpoint; manager trying to DELETE; product-service refused the relayed token |
| 404 | No inventory record or reservation for that id |
| 409 | Inventory already exists; insufficient stock (with `unavailable`); reservation in the wrong state; deleting while reserved; concurrent modification |
| 503 | product-service unreachable when creating inventory |

## Postman requests (copy and paste)

In Postman, click **Import** and paste any command below; it becomes a request. Rename it to the title shown.

Use the same Postman environment as the [product-service requests](product-service.md#postman-requests-copy-and-paste), plus:

| Variable | Value |
|---|---|
| `baseUrl` | `http://localhost:8080` (the gateway) |
| `inventoryUrl` | `http://localhost:8084` (inventory-service directly; the gateway doesn't route `/internal`) |
| `serviceToken` | a service token for I11–I16 (see below). It expires after 5 minutes |
| `adminToken` | the `accessToken` from request **I0**. It expires after 15 minutes |
| `productId` | the id of an existing product (create one with product-service request P6) |
| `orderId` | any order id you choose, e.g. `order-1001` |

They're listed in a sensible order for testing: log in, create stock, manage it, reserve for an order, then confirm, release or return.

### I0. Admin login (get `adminToken`)

```bash
curl -X POST "{{baseUrl}}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"email":"{{adminEmail}}","password":"{{adminPassword}}"}'
```

### Stock management (ADMIN or MANAGER)

#### I1. Create inventory record

```bash
curl -X POST "{{baseUrl}}/api/admin/inventory" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"productId":"{{productId}}","initialQuantity":20,"lowStockThreshold":5}'
```

#### I2. Get inventory record

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory/{{productId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I3. List inventory

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I4. List low-stock items

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory?lowStock=true&page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I5. Restock

```bash
curl -X POST "{{baseUrl}}/api/admin/inventory/{{productId}}/restock" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"quantity":30,"reason":"Delivery #42"}'
```

#### I6. Adjust stock (negative example)

`delta` may be positive or negative; `reason` is required.

```bash
curl -X POST "{{baseUrl}}/api/admin/inventory/{{productId}}/adjust" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"delta":-3,"reason":"Damaged in warehouse"}'
```

#### I7. Change low-stock threshold

```bash
curl -X PATCH "{{baseUrl}}/api/admin/inventory/{{productId}}/threshold" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"lowStockThreshold":10}'
```

#### I8. Stock movement history

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory/{{productId}}/movements?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

### Public availability (no token)

#### I9. Availability of one product

```bash
curl -X GET "{{baseUrl}}/api/inventory/products/{{productId}}"
```

#### I10. Availability of several products

Separate up to 100 ids with commas. Unknown ids come back as out of stock.

```bash
curl -X GET "{{baseUrl}}/api/inventory/availability?productIds={{productId}},unknown-product-id"
```

### Reservations for services (direct to port 8084, service token)

Normally only order-service calls these. To try them by hand, mint a 5-minute service token from the project root. The script reads `SERVICE_JWT_SECRET` from `docker/.env` and prints only the token:

```bash
python - <<'EOF'
import base64, hashlib, hmac, json, re, time
secret = re.search(r'^SERVICE_JWT_SECRET=(.*)$', open('docker/.env').read(), re.M).group(1).strip()
enc = lambda d: base64.urlsafe_b64encode(json.dumps(d).encode()).rstrip(b'=').decode()
now = int(time.time())
body = enc({"alg": "HS256", "typ": "JWT"}) + "." + enc({"iss": "shopsphere", "sub": "manual-test", "type": "SERVICE",
                                                      "roles": ["ROLE_SERVICE"], "iat": now, "exp": now + 300})
sig = base64.urlsafe_b64encode(hmac.new(base64.b64decode(secret), body.encode(), hashlib.sha256).digest()).rstrip(b'=').decode()
print(body + "." + sig)
EOF
```

Put the output in the `serviceToken` variable. With `{{adminToken}}` instead, these requests return 401.

#### I11. Reserve stock for an order

Returns 201 the first time and 200 if you send the identical request again. 409 if there isn't enough stock.

```bash
curl -X POST "{{inventoryUrl}}/internal/inventory/reservations" \
  -H "Authorization: Bearer {{serviceToken}}" \
  -H "Content-Type: application/json" \
  -d '{"orderId":"{{orderId}}","items":[{"productId":"{{productId}}","quantity":2}]}'
```

#### I12. Reserve more than available (expect 409)

```bash
curl -X POST "{{inventoryUrl}}/internal/inventory/reservations" \
  -H "Authorization: Bearer {{serviceToken}}" \
  -H "Content-Type: application/json" \
  -d '{"orderId":"order-too-big","items":[{"productId":"{{productId}}","quantity":10000}]}'
```

#### I13. Get reservation (internal)

```bash
curl -X GET "{{inventoryUrl}}/internal/inventory/reservations/{{orderId}}" \
  -H "Authorization: Bearer {{serviceToken}}"
```

#### I14. Confirm reservation (payment succeeded)

```bash
curl -X POST "{{inventoryUrl}}/internal/inventory/reservations/{{orderId}}/confirm" \
  -H "Authorization: Bearer {{serviceToken}}"
```

#### I15. Release reservation (order cancelled)

Works only on a RESERVED reservation; releasing a confirmed one gets 409. To try it, reserve with a new `orderId` first.

```bash
curl -X POST "{{inventoryUrl}}/internal/inventory/reservations/{{orderId}}/release" \
  -H "Authorization: Bearer {{serviceToken}}"
```

#### I16. Return stock of a confirmed reservation (order refunded)

Works only on a CONFIRMED reservation (after I14); the units go back on hand. Sending it again is a no-op; on a RESERVED, RELEASED or EXPIRED reservation it gets 409.

```bash
curl -X POST "{{inventoryUrl}}/internal/inventory/reservations/{{orderId}}/return" \
  -H "Authorization: Bearer {{serviceToken}}"
```

### Reservation administration (ADMIN or MANAGER)

#### I17. List reservations

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory/reservations?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I18. List reservations by status

`status` is `RESERVED`, `CONFIRMED`, `RELEASED`, `EXPIRED` or `RETURNED`.

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory/reservations?status=RESERVED&page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I19. Get reservation (admin)

```bash
curl -X GET "{{baseUrl}}/api/admin/inventory/reservations/{{orderId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### I20. Release stuck reservation (admin)

```bash
curl -X POST "{{baseUrl}}/api/admin/inventory/reservations/{{orderId}}/release" \
  -H "Authorization: Bearer {{adminToken}}"
```

### Deleting (ADMIN only)

#### I21. Delete inventory record

Fails with 409 while any units are reserved.

```bash
curl -X DELETE "{{baseUrl}}/api/admin/inventory/{{productId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```
