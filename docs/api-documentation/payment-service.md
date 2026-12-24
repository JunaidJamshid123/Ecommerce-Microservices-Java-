# payment-service API

payment-service charges a card for a **PENDING order** and tells order-service when the payment succeeds, which confirms the order and its stock. Admins can refund. The card processor is **simulated** (`FakePaymentProvider`), standing in for a real provider such as Stripe in test mode. Errors use the same RFC 9457 problem format as the other services (see the [API conventions](README.md)).

| Area | Base path | Access | Through the gateway? |
|---|---|---|---|
| Payments | `/api/payments` | any signed-in user (own orders and payments only) | yes |
| Payment administration | `/api/admin/payments` | `ROLE_ADMIN` or `ROLE_MANAGER` | yes |

Swagger UI: http://localhost:8080/swagger-ui.html (pick **payment-service**) or http://localhost:8085/swagger-ui.html.

## How a payment flows

```
POST /api/payments (Idempotency-Key)
  ├─ read the order from order-service (/internal, service token): must be yours, PENDING and not expired
  ├─ save the payment as PROCESSING          (at most one live payment per order)
  ├─ charge the card                         (no database transaction is open during the charge)
  ├─ declined ──▶ FAILED                     (order stays PENDING; pay again with a new key)
  └─ approved ──▶ SUCCEEDED ──▶ order-service: PENDING → CONFIRMED, inventory confirms the stock
                     ├─ order expired/cancelled meanwhile (409) ──▶ money refunded automatically ──▶ REFUNDED
                     └─ order-service unreachable ──▶ stays SUCCEEDED with orderConfirmed=false; the reconciliation job retries every minute

POST /api/admin/payments/{id}/refund
  └─ order-service: CONFIRMED → REFUNDED, inventory puts the stock back on hand ──▶ money refunded ──▶ REFUNDED
     (409 once the order has SHIPPED)
```

| Status | Meaning |
|---|---|
| PROCESSING | Being charged. A payment stuck here for 10 minutes (e.g. the service stopped mid-charge) is marked FAILED by the reconciliation job |
| SUCCEEDED | Money taken. `orderConfirmed` tells whether order-service has confirmed the order yet |
| FAILED | Declined or timed out; `failureReason` says why. Does not block another attempt |
| REFUNDED | Money returned, by an admin or automatically; `refundReason`, `refundedBy`, `refundedAt` say how |

## Test cards

Any expiry date in the future and any 3–4 digit CVC.

| Number | Result |
|---|---|
| `4242424242424242` | succeeds (any other Luhn-valid number succeeds too) |
| `4000000000000002` | FAILED, "Card declined" |
| `4000000000009995` | FAILED, "Insufficient funds" |
| a number failing the Luhn check, e.g. `4242424242424241` | 400 "Card number is not valid." |

Card numbers are **never stored or logged**: the payment keeps only the brand (`VISA`, `MASTERCARD`, `AMEX`, `CARD`) and the last four digits.

## Payments (`/api/payments`)

| Method | Path | Body | Success |
|---|---|---|---|
| POST | `/api/payments` + header `Idempotency-Key: <your unique key>` | see below | **201** new payment (SUCCEEDED, FAILED or REFUNDED); **200** if this key was already used for this order (the same payment is returned, nothing is charged again) |
| GET | `/api/payments?orderId=&page=0&size=20` | none | 200 page of my payments, newest first; `orderId` optional |
| GET | `/api/payments/{paymentId}` | none | 200; 404 for someone else's payment |

```json
{ "orderId": "82e8822b-e070-4515-b75b-fc8966b2e85a",
  "card": { "number": "4242424242424242", "expiryMonth": 12, "expiryYear": 2030, "cvc": "123" } }
```

```json
{ "id": "5f0c1d7e-…", "orderId": "82e8822b-…", "orderNumber": "SS-20261224-5GMVGV", "userId": "2e56df77-…",
  "amount": 599.97, "currency": "USD", "status": "SUCCEEDED", "cardBrand": "VISA", "cardLast4": "4242",
  "providerReference": "ch_3f9a…", "failureReason": null, "orderConfirmed": true,
  "refundReason": null, "refundedBy": null, "refundedAt": null,
  "createdAt": "2026-12-24T10:01:00Z", "updatedAt": "2026-12-24T10:01:00Z" }
```

Rules:
- **The amount always comes from order-service**, never from the request.
- **Idempotency:** the key is unique per user (at most 100 characters). Send the same key again, e.g. after a timeout, and you get the same payment back with 200. The same key for a *different* order gets 409. Use a new key for each new attempt, for example a UUID.
- **One live payment per order:** while a payment is PROCESSING, SUCCEEDED or REFUNDED, another attempt for the same order gets 409. A database unique index enforces this, so two simultaneous requests can't both charge. FAILED attempts don't count.
- Only the order's owner can pay (404 otherwise). The order must be PENDING and not past its `expiresAt` (409).

## Payment administration (`/api/admin/payments`)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/admin/payments?status=SUCCEEDED&orderId=&page=0&size=20` | none | 200 page, newest first; both filters optional |
| GET | `/api/admin/payments/{paymentId}` | none | 200 |
| POST | `/api/admin/payments/{paymentId}/refund` | `{"reason":"Damaged in transit"}` | 200 REFUNDED; repeating is a no-op |

Only SUCCEEDED payments can be refunded (409 otherwise). order-service is told first: the order becomes **REFUNDED** and inventory puts the units back on hand (a `RETURNED` stock movement). If the order has already shipped, order-service refuses with 409, and nothing is refunded.

## Domain events

payment-service records an event in its `outbox_events` table **in the same transaction** as the payment change (Flyway `V2__create_outbox_and_user_email.sql`, which also adds `payments.user_email`, copied from the order so the email needs no extra lookup). `OutboxPublisher` sends it to the RabbitMQ topic exchange `shopsphere.events` about a second later, with publisher confirms; notification-service emails the customer ([notification-service.md](notification-service.md)).

| Event | Routing key | Recorded when |
|---|---|---|
| `PaymentSucceeded` | `payment.succeeded` | the card is charged |
| `PaymentFailed` | `payment.failed` | the card is declined, or the reconciliation job times out a payment stuck in PROCESSING (includes `failureReason`) |
| `PaymentRefunded` | `payment.refunded` | an admin refunds, or the automatic refund runs because the order expired or was cancelled meanwhile (includes `refundReason`, `refundedBy`) |

An automatic refund therefore records both `PaymentSucceeded` and `PaymentRefunded`. Rejected requests (validation, 409) record nothing. Builders are in `service/PaymentEvents.java`.

## Error summary

| Status | When |
|---|---|
| 400 | Validation failure (with an `errors` map); missing `Idempotency-Key`; invalid card number; expired card |
| 401 | Missing or invalid token |
| 403 | Customer on `/api/admin/payments` |
| 404 | Payment or order not found, or not yours |
| 409 | Order not PENDING or expired; order already has a live payment; key reused for another order; refunding a non-succeeded payment; order already shipped |
| 503 | order-service unreachable before the charge |

## Postman requests (copy and paste)

In Postman, click **Import** and paste any command below; it becomes a request. Rename it to the title shown.

Use the same environment as the [order-service requests](order-service.md#postman-requests-copy-and-paste), plus:

| Variable | Value |
|---|---|
| `orderId` | a PENDING order of the customer (order-service **O5**) |
| `paymentId` | the `id` returned by **PAY1** |

In Postman you can set the key to `{{$guid}}`, which generates a new key for each send. To test a replay, paste a fixed value instead.

### Paying

#### PAY1. Pay for my order (succeeds)

```bash
curl -X POST "{{baseUrl}}/api/payments" \
  -H "Authorization: Bearer {{accessToken}}" \
  -H "Idempotency-Key: pay-{{orderId}}-1" \
  -H "Content-Type: application/json" \
  -d '{"orderId":"{{orderId}}","card":{"number":"4242424242424242","expiryMonth":12,"expiryYear":2030,"cvc":"123"}}'
```

#### PAY2. Send the same request again (200, same payment, no second charge)

Send PAY1 again unchanged.

#### PAY3. Pay with a declined card (use a new PENDING order)

```bash
curl -X POST "{{baseUrl}}/api/payments" \
  -H "Authorization: Bearer {{accessToken}}" \
  -H "Idempotency-Key: pay-{{orderId}}-declined" \
  -H "Content-Type: application/json" \
  -d '{"orderId":"{{orderId}}","card":{"number":"4000000000000002","expiryMonth":12,"expiryYear":2030,"cvc":"123"}}'
```

#### PAY4. List my payments

```bash
curl -X GET "{{baseUrl}}/api/payments?page=0&size=20" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### PAY5. Payments for one order

```bash
curl -X GET "{{baseUrl}}/api/payments?orderId={{orderId}}" \
  -H "Authorization: Bearer {{accessToken}}"
```

#### PAY6. Get my payment

```bash
curl -X GET "{{baseUrl}}/api/payments/{{paymentId}}" \
  -H "Authorization: Bearer {{accessToken}}"
```

### Administration (ADMIN or MANAGER)

#### PAY7. List all payments

```bash
curl -X GET "{{baseUrl}}/api/admin/payments?page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### PAY8. List failed payments

```bash
curl -X GET "{{baseUrl}}/api/admin/payments?status=FAILED" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### PAY9. Get any payment

```bash
curl -X GET "{{baseUrl}}/api/admin/payments/{{paymentId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### PAY10. Refund a payment (order must not be shipped)

```bash
curl -X POST "{{baseUrl}}/api/admin/payments/{{paymentId}}/refund" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"reason":"Damaged in transit"}'
```
