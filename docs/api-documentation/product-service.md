# product-service API

Call these through the API Gateway at `http://localhost:8080`. Errors use the same RFC 9457 problem format as user-service (see the [API conventions](README.md)).

| Area | Access |
|---|---|
| `GET /api/products/**`, `GET /api/categories/**` | **Public**, no token needed. Only ACTIVE products and active categories are visible |
| `/api/admin/products/**`, `/api/admin/categories/**` | `ROLE_ADMIN` or `ROLE_MANAGER`; **DELETE is `ROLE_ADMIN` only** |

## Public catalog

### Search and browse products

`GET /api/products`

| Query parameter | Description |
|---|---|
| `q` | Text search in name, brand, description and tags. Case-insensitive and matches part of a word (`gam` finds "Gamer"). Max 100 characters; treated as plain text, not a regular expression |
| `categoryId` | Products in this category **or any of its subcategories** |
| `brand` | Exact brand, case-insensitive |
| `minPrice`, `maxPrice` | Inclusive price range; `minPrice` must not be greater than `maxPrice` |
| `tag` | Exact tag, case-insensitive |
| `sort` | `NEWEST` (default), `PRICE_ASC`, `PRICE_DESC` or `NAME_ASC` |
| `page`, `size` | Page numbers start at 0; `size` is 1–100 (default 20) |

```bash
curl "http://localhost:8080/api/products?q=laptop&minPrice=500&maxPrice=1500&sort=PRICE_ASC&page=0&size=20"
```

Response (`PageResponse<ProductResponse>`):

```json
{
  "content": [
    {
      "id": "6b07e2a4fe0c53bc00171c4c",
      "sku": "LAP-X1-16GB",
      "name": "Acme Book 14",
      "slug": "acme-book-14",
      "description": "Lightweight 14-inch laptop",
      "brand": "Acme",
      "category": { "id": "6b07e2a4fe0c53bc00171c4b", "name": "Laptops", "slug": "laptops" },
      "price": 999.99,
      "currency": "USD",
      "images": ["https://cdn.example.com/lap-x1.jpg"],
      "attributes": { "RAM": "16 GB", "CPU": "8 cores" },
      "tags": ["laptop", "work"],
      "status": "ACTIVE",
      "createdAt": "2026-11-26T10:15:30.123Z",
      "updatedAt": "2026-11-26T10:15:30.123Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1
}
```

### Product details

| Method | Path | Notes |
|---|---|---|
| GET | `/api/products/{id}` | 404 if the product doesn't exist or isn't ACTIVE |
| GET | `/api/products/slug/{slug}` | Same, looked up by slug (for product page URLs) |

### Categories

| Method | Path | Notes |
|---|---|---|
| GET | `/api/categories` | The active category **tree**: top-level categories with nested `children`, sorted by name |
| GET | `/api/categories/{id}` | One active category with its active subtree |
| GET | `/api/categories/slug/{slug}` | Same, by slug |

If a category or any of its ancestors is inactive, it is hidden, along with its whole subtree and the products in it, which the category filter no longer finds.

```json
[
  { "id": "…", "name": "Electronics", "slug": "electronics", "description": null, "parentId": null,
    "active": true, "createdAt": "…", "updatedAt": "…",
    "children": [
      { "id": "…", "name": "Laptops", "slug": "laptops", "parentId": "…", "active": true, "children": [] }
    ] }
]
```

## Product management (`/api/admin/products`)

| Method | Path | Body | Roles | Success |
|---|---|---|---|---|
| GET | `/api/admin/products` | none. Same query parameters as the public search, plus `status` (`DRAFT`, `ACTIVE`, `ARCHIVED`) | ADMIN, MANAGER | 200 + page (all statuses unless `status` is given) |
| GET | `/api/admin/products/{id}` | none | ADMIN, MANAGER | 200 |
| POST | `/api/admin/products` | `ProductRequest` | ADMIN, MANAGER | 201 |
| PUT | `/api/admin/products/{id}` | `ProductRequest` | ADMIN, MANAGER | 200 |
| PATCH | `/api/admin/products/{id}/status` | `{"status":"ACTIVE"}` | ADMIN, MANAGER | 200 |
| DELETE | `/api/admin/products/{id}` | none | **ADMIN** | 204 |

`ProductRequest`:

| Field | Required | Rules |
|---|---|---|
| `sku` | yes | Letters, digits and dashes, max 64. Stored upper-case and **unique** (duplicate → 409) |
| `name` | yes | Max 200 |
| `description` | no | Max 5000 |
| `brand` | no | Max 100 |
| `categoryId` | yes | Must be an existing category (otherwise 400) |
| `price` | yes | Greater than 0, at most 2 decimals |
| `currency` | no | 3-letter ISO code (`USD`, `EUR`, …); defaults to `USD` |
| `images` | no | Up to 20 `http(s)` URLs; the first one is the main image |
| `attributes` | no | Up to 50 key/value pairs, e.g. `{"RAM":"16 GB"}`. Keys may not contain `.` or `$` |
| `tags` | no | Up to 30; stored lower-case with duplicates removed |
| `status` | no | `DRAFT` (default on create), `ACTIVE` or `ARCHIVED`; unchanged when left out on update |

How products behave:
- **Slug:** generated from the name on creation (`"Acme Book 14"` → `acme-book-14`; `-2`, `-3`, … are added if it's taken). It **does not change** when the product is renamed, so existing product URLs keep working.
- **Updates:** `PUT` replaces all editable fields.
- **Status:** `DRAFT` products are hidden from the public catalog. `ARCHIVED` is meant for products that are no longer sold but should stay resolvable, for example from past orders. Prefer archiving over deleting.
- **Concurrent edits:** two simultaneous edits of the same product make the second one fail with **409**. This is optimistic locking; reload the product and try again.

```bash
curl -X POST http://localhost:8080/api/admin/products \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H "Content-Type: application/json" \
  -d '{"sku":"LAP-X1-16GB","name":"Acme Book 14","brand":"Acme","categoryId":"<categoryId>",
       "price":999.99,"tags":["laptop","work"],"attributes":{"RAM":"16 GB"},
       "images":["https://cdn.example.com/lap-x1.jpg"],"status":"ACTIVE"}'
```

## Category management (`/api/admin/categories`)

| Method | Path | Body | Roles | Success |
|---|---|---|---|---|
| GET | `/api/admin/categories` | none | ADMIN, MANAGER | 200 + flat list of **all** categories (active and inactive), sorted by name |
| GET | `/api/admin/categories/{id}` | none | ADMIN, MANAGER | 200 |
| POST | `/api/admin/categories` | `CategoryRequest` | ADMIN, MANAGER | 201 |
| PUT | `/api/admin/categories/{id}` | `CategoryRequest` | ADMIN, MANAGER | 200 |
| DELETE | `/api/admin/categories/{id}` | none | **ADMIN** | 204 |

`CategoryRequest`: `{name (required, max 100), description?, parentId?, active?}`

- **`parentId`:** leave it out (or set it to null) for a top-level category. It must be an existing category.
- **No cycles:** a category can't be its own parent or be moved under one of its own subcategories (400).
- **`active`:** `true` by default on create, and unchanged when left out on update.
- **Slug:** generated from the name, unique, and stable after creation.
- **Deleting:** only **empty** categories can be deleted. If a category still has subcategories or products, the request fails with **409**; move or delete them first.

## Error summary

| Status | When |
|---|---|
| 400 | Validation failure (with an `errors` map); invalid query parameter (`sort`, `size`, price range, non-numeric price); unknown category or parent; category cycle |
| 401 | Missing or invalid token on a protected endpoint |
| 403 | Customer on an admin endpoint; manager trying to DELETE |
| 404 | Unknown id or slug, or a product or category that isn't public |
| 409 | Duplicate SKU; deleting a non-empty category; concurrent modification |

## Postman requests (copy and paste)

In Postman, click **Import** and paste any command below; it becomes a request. Rename it to the title shown.

The commands use Postman variables. Create an environment with:

| Variable | Value |
|---|---|
| `baseUrl` | `http://localhost:8080` (the gateway) |
| `adminEmail`, `adminPassword` | the `ADMIN_EMAIL` / `ADMIN_PASSWORD` from your `docker/.env` |
| `adminToken` | the `accessToken` from request **P0**. It expires after 15 minutes; run P0 again to renew it |
| `categoryId`, `subCategoryId`, `productId`, `productSlug`, `categorySlug` | the `id`/`slug` values from the create responses |

They're listed in a sensible order for testing: log in, create a category, create a product, then browse.

### P0. Admin login (get `adminToken`)

```bash
curl -X POST "{{baseUrl}}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"email":"{{adminEmail}}","password":"{{adminPassword}}"}'
```

### Category management (ADMIN or MANAGER)

#### P1. Create top-level category

```bash
curl -X POST "{{baseUrl}}/api/admin/categories" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"name":"Electronics","description":"Phones, laptops and accessories"}'
```

#### P2. Create subcategory

```bash
curl -X POST "{{baseUrl}}/api/admin/categories" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"name":"Laptops","description":"Portable computers","parentId":"{{categoryId}}"}'
```

#### P3. List all categories (admin)

```bash
curl -X GET "{{baseUrl}}/api/admin/categories" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P4. Get category by id (admin)

```bash
curl -X GET "{{baseUrl}}/api/admin/categories/{{subCategoryId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P5. Update category

```bash
curl -X PUT "{{baseUrl}}/api/admin/categories/{{subCategoryId}}" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"name":"Laptops","description":"Laptops and notebooks","parentId":"{{categoryId}}","active":true}'
```

### Product management (ADMIN or MANAGER)

#### P6. Create product

```bash
curl -X POST "{{baseUrl}}/api/admin/products" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"sku":"LAP-X1-16GB","name":"Acme Book 14","description":"Lightweight 14-inch laptop","brand":"Acme","categoryId":"{{subCategoryId}}","price":999.99,"currency":"USD","images":["https://cdn.example.com/lap-x1.jpg"],"attributes":{"RAM":"16 GB","CPU":"8 cores"},"tags":["laptop","work"],"status":"DRAFT"}'
```

#### P7. List products (admin, all statuses)

```bash
curl -X GET "{{baseUrl}}/api/admin/products?page=0&size=20&sort=NEWEST" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P8. List products by status (admin)

```bash
curl -X GET "{{baseUrl}}/api/admin/products?status=DRAFT&page=0&size=20" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P9. Get product by id (admin, any status)

```bash
curl -X GET "{{baseUrl}}/api/admin/products/{{productId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P10. Update product

`PUT` replaces every editable field, so send the full product.

```bash
curl -X PUT "{{baseUrl}}/api/admin/products/{{productId}}" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"sku":"LAP-X1-16GB","name":"Acme Book 14 (2026)","description":"Lightweight 14-inch laptop, new model","brand":"Acme","categoryId":"{{subCategoryId}}","price":949.99,"currency":"USD","images":["https://cdn.example.com/lap-x1.jpg"],"attributes":{"RAM":"16 GB","CPU":"8 cores"},"tags":["laptop","work","sale"]}'
```

#### P11. Publish product (change status to ACTIVE)

```bash
curl -X PATCH "{{baseUrl}}/api/admin/products/{{productId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"ACTIVE"}'
```

#### P12. Archive product

```bash
curl -X PATCH "{{baseUrl}}/api/admin/products/{{productId}}/status" \
  -H "Authorization: Bearer {{adminToken}}" \
  -H "Content-Type: application/json" \
  -d '{"status":"ARCHIVED"}'
```

### Public catalog (no token)

Only ACTIVE products show here, so run **P11** first.

#### P13. Search products

```bash
curl -X GET "{{baseUrl}}/api/products?q=acme&minPrice=500&maxPrice=1500&sort=PRICE_ASC&page=0&size=20"
```

#### P14. Products in a category (includes subcategories)

```bash
curl -X GET "{{baseUrl}}/api/products?categoryId={{categoryId}}&page=0&size=20"
```

#### P15. Filter products by brand and tag

```bash
curl -X GET "{{baseUrl}}/api/products?brand=acme&tag=laptop"
```

#### P16. Get product by id (public)

```bash
curl -X GET "{{baseUrl}}/api/products/{{productId}}"
```

#### P17. Get product by slug

```bash
curl -X GET "{{baseUrl}}/api/products/slug/{{productSlug}}"
```

#### P18. Category tree

```bash
curl -X GET "{{baseUrl}}/api/categories"
```

#### P19. Get category by id (public)

```bash
curl -X GET "{{baseUrl}}/api/categories/{{categoryId}}"
```

#### P20. Get category by slug

```bash
curl -X GET "{{baseUrl}}/api/categories/slug/{{categorySlug}}"
```

### Deleting (ADMIN only)

#### P21. Delete product

```bash
curl -X DELETE "{{baseUrl}}/api/admin/products/{{productId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```

#### P22. Delete category

Only works for an empty category (no subcategories or products), otherwise 409. Delete the subcategory first, then the parent.

```bash
curl -X DELETE "{{baseUrl}}/api/admin/categories/{{subCategoryId}}" \
  -H "Authorization: Bearer {{adminToken}}"
```
