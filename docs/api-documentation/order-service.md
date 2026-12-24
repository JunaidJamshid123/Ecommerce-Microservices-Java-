# order-service API

order-service owns **shopping carts** and **orders**. At checkout it reads current prices from product-service, the shipping address from user-service, and reserves the stock in inventory-service. payment-service confirms (or refunds) orders through an internal API. Errors use the same RFC 9457 problem format as the other services (see the [API conventions](README.md)).

| Area | Base path | Access | Through the gateway? |
|---|---|---|---|
| Cart | `/api/cart` | any signed-in user (own cart only) | yes |
| Orders | `/api/orders` | any signed-in user (own orders only) | yes |
| Order administration | `/api/admin/orders` | `ROLE_ADMIN` or `ROLE_MANAGER` | yes |
| Internal (for payment-service) | `/internal/orders` | service tokens only (`ROLE_SERVICE`) | **no** |

Swagger UI: http://localhost:8080/swagger-ui.html (pick **order-service**) or http://localhost:8083/swagger-ui.html.

## How an order flows

```
PUT /api/cart/items/{productId}  ──▶ cart lines (product must be ACTIVE; price snapshot)
POST /api/orders/checkout        ──▶ re-read prices ─▶ copy address ─▶ reserve stock (all-or-nothing) ─▶ order PENDING, cart emptied
        ├── payment succeeds (payment-service)       ──▶ CONFIRMED  (inventory confirm: stock leaves on-hand)
        │        ├── SHIPPED ──▶ DELIVERED
        │        └── admin refunds the payment        ──▶ REFUNDED   (inventory return: stock back on hand)
        ├── customer or admin cancels                 ──▶ CANCELLED  (inventory release)
        └── nobody pays within 14 minutes             ──▶ EXPIRED    (inventory release, by a background job)
```

| From | Allowed to | Who | Side effect in inventory |
|---|---|---|---|
| PENDING | CONFIRMED | payment-service after a successful payment; admin/manager as a manual override (e.g. bank transfer) | reservation confirmed |
| PENDING | CANCELLED | the customer, or admin/manager | reservation released |
| PENDING | EXPIRED | the expiry job only | reservation released |
| CONFIRMED | SHIPPED | admin/manager | none |
| CONFIRMED | REFUNDED | payment-service only (admin refunds the payment) | reservation returned |
| SHIPPED | DELIVERED | admin/manager | none |

Any other change gets **409**. CANCELLED, EXPIRED, DELIVERED and REFUNDED are final. The admin PATCH can't set EXPIRED or REFUNDED.
The normal way to confirm an order is to pay for it ([payment-service](payment-service.md)); the admin "CONFIRMED" PATCH remains for payments made outside the system.

## Cart (`/api/cart`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/cart` | none | 200 `CartResponse` (empty cart if nothing was added) |
| PUT | `/api/cart/items/{productId}` | `{"quantity":2}` | 200 `CartResponse`; adds the product or **sets** its quantity |
| DELETE | `/api/cart/items/{productId}` | none | 200 `CartResponse`; 404 if the product isn't in the cart |
| DELETE | `/api/cart` | none | 204 |

```json
{ "items": [ { "productId": "6b17eedca71729a4a17e5a15", "sku": "PHN-001", "productName": "Phone X",
               "unitPrice": 499.99, "quantity": 2, "lineTotal": 999.98 } ],
  "currency": "USD", "totalQuantity": 2, "subtotal": 999.98, "updatedAt": "2026-12-24T10:00:00Z" }
```

Rules:
- The product is looked up in product-service's public catalog. Only **ACTIVE** products can be added (400 otherwise). Name, SKU and price are copied into the line.
- **One currency per cart:** adding a EUR product to a USD cart gets 400.
- Quantity is 1–100 per line; at most 50 different products.
- The cart shows the price seen when the line was last set. Checkout always uses the **current** price.

## Orders (`/api/orders`)

| Method | Path | Body | Success |
|---|---|---|---|
| POST | `/api/orders/checkout` | `{"addressId":"<one of your address ids>"}` | **201** `OrderResponse` + `Location` header |
| GET | `/api/orders?page=0&size=20` | none | 200 page of `OrderSummaryResponse`, newest first |
| GET | `/api/orders/{orderId}` | none | 200 `OrderResponse`; **404** for someone else's order |
| POST | `/api/orders/{orderId}/cancel` | none | 200; only PENDING orders (409 otherwise) |

Checkout happens in one database transaction:
1. Lock the cart (two checkouts at once cannot both use it). An empty cart gets **400**.
2. Read the address from user-service, using the caller's own token. An unknown or someone else's address gets **400**.
3. Re-read every product. A product that's no longer ACTIVE gets **400**; nothing is reserved.
4. Reserve all lines in inventory-service with order-service's **service token**. If stock is short you get **409** with the shortages, and the cart is kept:
   ```json
   { "status": 409, "detail": "Not enough stock for 1 product(s) in your cart.",
     "unavailable": [ { "productId": "6b17…", "requested": 5, "available": 2 } ] }
   ```
5. Save the order as PENDING with `expiresAt` = now + 14 minutes (inventory holds the stock for 15), record the history, and empty the cart.

If saving fails after stock was reserved, the reservation is released again (compensation). If even that fails, inventory's own 15-minute expiry frees it.

```json
{ "id": "0d6a3c55-7a0e-4d3e-9a51-3f8e3c0b9c11", "orderNumber": "SS-20261224-7KQ2MX",
  "userId": "2e56df77-…", "userEmail": "customer@example.com",
  "status": "PENDING", "currency": "USD", "totalAmount": 999.98,
  "items": [ { "productId": "6b17…", "sku": "PHN-001", "productName": "Phone X",
               "unitPrice": 499.99, "quantity": 2, "lineTotal": 999.98 } ],
  "shippingAddress": { "addressLine": "1 Main Street", "city": "Lahore", "state": "Punjab",
                       "country": "Pakistan", "postalCode": "54000" },
  "expiresAt": "2026-12-24T10:14:00Z",
  "history": [ { "fromStatus": null, "toStatus": "PENDING", "changedBy": "2e56df77-…",
                 "note": "Order placed", "changedAt": "2026-12-24T10:00:00Z" } ],
  "createdAt": "2026-12-24T10:00:00Z", "updatedAt": "2026-12-24T10:00:00Z" }
```

`OrderSummaryResponse` (list rows): `id`, `orderNumber`, `userId`, `status`, `currency`, `totalAmount`, `itemCount`, `createdAt`.

The order id is also the inventory reservation's `orderId`, so `GET /api/admin/inventory/reservations/{orderId}` shows the stock held for an order. The shipping address is a **copy**: editing or deleting the address later doesn't change the order.

## Order administration (`/api/admin/orders`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/admin/orders?status=PENDING&page=0&size=20` | none | 200 page, newest first; `status` is optional |
| GET | `/api/admin/orders/{orderId}` | none | 200 `OrderResponse` |
| PATCH | `/api/admin/orders/{orderId}/status` | `{"status":"CONFIRMED","note":"Paid by bank transfer"}` | 200; see the transition table above |

An order whose `expiresAt` has passed can no longer be confirmed or paid (409), even if the expiry job hasn't run yet.

## Internal API (for payment-service)

Not routed by the gateway; call port 8083 directly. Only **service tokens** are accepted (`ROLE_SERVICE`, signed with `SERVICE_JWT_SECRET`); a user token, even an admin's, gets 401. payment-service signs these tokens with subject `payment-service`, which is recorded as `changedBy` in the order history.

| Method | Path | Body | What it does |
|---|---|---|---|
| GET | `/internal/orders/{orderId}` | none | 200 `OrderResponse`; payment-service reads the owner, status, amount and `expiresAt` before charging |
| POST | `/internal/orders/{orderId}/payment-succeeded` | `{"paymentId":"…"}` | PENDING → CONFIRMED, inventory confirms the stock, history note `Paid (payment <id>)`. Already CONFIRMED, SHIPPED or DELIVERED: 200, no change. Expired, cancelled or otherwise not payable: 409 (payment-service then refunds automatically) |
| POST | `/internal/orders/{orderId}/refund` | `{"paymentId":"…","reason":"Damaged in transit"}` | CONFIRMED → REFUNDED, inventory returns the stock to on hand. Already REFUNDED: 200, no change. Any other status (e.g. SHIPPED): 409, and payment-service refunds nothing |

If inventory refuses to confirm or return the stock, the order keeps its status and the call gets 409.

## Domain events

order-service writes an event to its `outbox_events` table **in the same transaction** as the order change (Flyway `V3__create_outbox.sql`), and `OutboxPublisher` sends it to the RabbitMQ topic exchange `shopsphere.events` about a second later, with publisher confirms. If RabbitMQ is down, events wait in the table; nothing is lost and the API keeps working. notification-service turns them into emails ([notification-service.md](notification-service.md)).

| Event | Routing key | Recorded when |
|---|---|---|
| `OrderPlaced` | `order.placed` | checkout succeeds (includes the items and `expiresAt`) |
| `OrderCancelled` | `order.cancelled` | the customer or an admin cancels |
| `OrderExpired` | `order.expired` | the expiry job expires an unpaid order |
| `OrderShipped` | `order.shipped` | an admin sets SHIPPED |
| `OrderDelivered` | `order.delivered` | an admin sets DELIVERED |

CONFIRMED and REFUNDED produce no order event (payment-service publishes `PaymentSucceeded` and `PaymentRefunded`). A failed checkout records nothing. Each event carries the customer's `userId` and `email` (from the order) and the order id, number, status, total and currency; builders are in `service/OrderEvents.java`.

## Error summary

| Status | When |
|---|---|
| 400 | Validation failure (with an `errors` map); empty cart; product not ACTIVE; mixed currencies; quantity over 100 or more than 50 lines; unknown address |
| 401 | Missing or invalid token; a user token on `/internal/orders` |
| 403 | Customer on `/api/admin/orders` |
| 404 | Order not found or not yours; removing a product that isn't in the cart |
| 409 | Not enough stock (with `unavailable`); status change not allowed; confirming or paying an expired order; refunding an order that isn't CONFIRMED; inventory refused to confirm, release or return |
| 503 | product-, user- or inventory-service unreachable |

## Postman requests (copy and paste)

In Postman, click **Import** and paste any command below; it becomes a request. Rename it to the title shown.

Use the same Postman environment as the [user-service](user-service.md) and [product-service requests](product-service.md#postman-requests-copy-and-paste), plus:

| Variable | Value |
|---|---|
| `baseUrl` | `http://localhost:8080` (the gateway) |
| `accessToken` | a **customer's** `accessToken` from user-service login (expires after 15 minutes) |
| `adminToken` | the admin's `accessToken` (inventory request I0) |
| `productId` | an ACTIVE product that has stock (product-service P6 + inventory I1) |
| `addressId` | the `id` of one of the customer's addresses (user-service: `POST /api/addresses`) |
| `orderId` | the `id` returned by **O5** |

### Cart

#### O1. Add a product to my cart

```bash
curl -X PUT "{{baseUrl}}/api/cart/items/{{productId}}" \
  -H "Authorization: Bearer {{accessToken}}" \
  -H "Content-Type: application/json" \
  -d '{"quantity":2}'
```

#### O2. Change the quantity

```bash
curl -X PUT "{{baseUrl}}/api/cart/items/{{productId}}" \
  -H "Authorization: Bearer {{accessToken}}" \
  -H "Content-Type: application/json" \
  -d '{"quantity":3}'
```

#### O3. Get my cart

```bash
curl -X GET "{{baseUrl}}/api/cart" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### O4. Remove a product from my cart

```bash
curl -X DELETE "{{baseUrl}}/api/cart/items/{{productId}}" \
  -H "Authorization: Bearer {{accessToken}}"
```

### Checkout and my orders

#### O5. Check out (add a product again first)

Returns 201 with the PENDING order; save its `id` as `orderId`. 409 with `unavailable` if stock is short.

```bash
curl -X POST "{{baseUrl}}/api/orders/checkout" \
  -H "Authorization: Bearer {{accessToken}}" \
  -H "Content-Type: application/json" \
  -d '{"addressId":"{{addressId}}"}'
```

#### O6. List my orders

```bash
curl -X GET "{{baseUrl}}/api/orders?page=0&size=20" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### O7. Get my order

```bash
curl -X GET "{{baseUrl}}/api/orders/{{orderId}}" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### O8. Cancel my order (PENDING only)

To try both cancel and payment, place a second order with O1 + O5. To pay for an order, use the [payment-service requests](payment-service.md#postman-requests-copy-and-paste) (PAY1).

```bash
curl -X POST "{{baseUrl}}/api/orders/{{orderId}}/cancel" \
  -H "Authorization: Bearer {{accessToken}}"
```

### Order administration (ADMIN or MANAGER)

#### O9. List all orders

```bash
curl -X GET "{{baseUrl}}/api/admin/orders?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### O10. List pending orders

```bash
curl -X GET "{{baseUrl}}/api/admin/orders?status=PENDING" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### O11. Get any order

```bash
curl -X GET "{{baseUrl}}/api/admin/orders/{{orderId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### O12. Confirm an order manually (override, e.g. paid by bank transfer)

Normally payment-service confirms the order when it is paid (PAY1).

```bash
curl -X PATCH "{{baseUrl}}/api/admin/orders/{{orderId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"CONFIRMED","note":"Paid"}'
```

#### O13. Mark as shipped

```bash
curl -X PATCH "{{baseUrl}}/api/admin/orders/{{orderId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"SHIPPED","note":"Tracking TRK-123"}'
```

#### O14. Mark as delivered

```bash
curl -X PATCH "{{baseUrl}}/api/admin/orders/{{orderId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"DELIVERED"}'
```

#### O15. Cancel an order as admin (PENDING only)

```bash
curl -X PATCH "{{baseUrl}}/api/admin/orders/{{orderId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"CANCELLED","note":"Customer called"}'
```
