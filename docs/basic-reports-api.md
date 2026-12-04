# Basic Reports V1

`RPT-001` delivers the catalog, partner and current Inventory reports at `/reports`. It consolidates the same records and active-status filters already available through the approved list APIs. Totals and the Product-by-Category breakdown use a single database statement, so concurrent writes cannot put them on different snapshots. The catalog and partner overview retains its original response. It reads aggregate counts and excludes stock balances, transaction data, and customer contacts.

| Method and path | Success |
|---|---|
| GET `/api/v1/reports/access` | `204`. Checks current permissions without running aggregate queries. The signed-in sidebar uses this response. |
| GET `/api/v1/reports/overview` | `200`. Returns the catalog and partner aggregates described below. |
| GET `/api/v1/reports/inventory?page=0&size=20&filter=ALL` | `200`. Returns the current stock summary and a paginated Product list. Omitting `filter` returns the low-stock list. |
| GET `/api/v1/reports/inventory/products/{productId}` | `200`. Returns the stock balance for one active Product. |
| GET `/api/v1/reports/inventory/movements` | `200`. Returns a paginated projection of recorded inventory movements. |

The overview, aggregate inventory and movement reports require a current authenticated session, a server-resolved `MANAGER` role and **all four** existing read permissions. Product stock lookup and Revenue Reports have their own gates below. The server checks each request independently. Anonymous or expired sessions receive `401`. Authenticated sessions that lack a required role or grant receive `403`. The API has no write operations.

| Role | Overview |
|---|---|
| MANAGER | Allowed with `CATEGORY_READ`, `PRODUCT_READ`, `SUPPLIER_READ` and `CUSTOMER_READ` |
| ADMIN | Denied without a qualifying Manager assignment and the required grants |
| SALES_STAFF | Denied without a qualifying Manager assignment and the required grants |
| WAREHOUSE_STAFF | Denied without a qualifying Manager assignment and the required grants |

The reports use the existing grants deployed by V1–V9 and add no permission or migration. The catalog contains proposed `INVENTORY_READ`, `REPORT_INVENTORY_READ`, and `REPORT_LOW_STOCK_READ` codes. The Inventory report uses the existing MANAGER report policy and does not require or activate these codes.

## Response and counts

- `products`, `categories`, `suppliers` and `customers` each contain numeric `total`, `active` and `inactive` counts. `total` includes both statuses and equals the sum of their counts.
- `productsByCategory` contains `{code, name, products}` rows with the same breakdown for products in each category. Rows include inactive categories and categories with no products. They are sorted by category code. Product status is independent of category status.
- Counts use fixed SQL aggregate queries in a read-only transaction. An empty database returns zero for each available count and an empty category list. Unavailable transaction metrics are omitted from the API and explicitly labeled unavailable on the page. The endpoint accepts no date or status filters and returns no per-customer rows.

## Current Inventory and low-stock Products

`summary` contains `activeSkus`, `totalQuantity`, `outOfStockSkus` and `lowStockSkus`. All four metrics use active Products and `inventory.quantity_on_hand`. Low stock includes zero and equals the count at or below `min_stock_level`. The Product's active status determines eligibility independently of Category status. A missing balance for any active Product returns `409 BUSINESS_CONFLICT` for this route. The catalog and partner overview remains available.

The optional `filter` accepts `ALL` for all active Products, `LOW` for quantities at or below the threshold (the default), or `OUT` for zero stock. The summary always covers all active Products. `totalElements` and `totalPages` count only matches for the selected filter.

The response retains `items`, `page`, `size`, `totalElements` and `totalPages`. Each item contains `sku`, `productName`, `categoryName`, `quantityOnHand`, `minStockLevel`, and `stockStatus`. The status is `OUT_OF_STOCK` at zero, `LOW_STOCK` for positive quantities at or below the threshold, and `NORMAL` above the threshold. Rows are sorted by SKU and Product ID. Paging is zero-based, with size 1–100 (default 20). Quantities and thresholds are decimal strings to preserve exact BIGINT values and larger totals. The summary, pagination totals and page share one MySQL statement snapshot.

### Product Stock Visibility V1

Product detail requests the lookup when the server advertises `INVENTORY_READ`. The endpoint also requires `INVENTORY_READ` and keeps its existing path and response. Opening Product detail still requires Product access. The lookup adds no role grants and leaves the TV2 Inventory routes unchanged.

The lookup accepts an exact positive decimal Product ID and returns only `productId`, `sku`, `productName`, `quantityOnHand`, `minStockLevel` and `stockStatus`. ID, quantity, and threshold are decimal strings. Status follows the inventory report rules. An invalid ID returns `400`, an unknown or inactive Product returns `404`, and a missing balance for an active Product returns `409 BUSINESS_CONFLICT`. The Product list makes no stock requests.

## Inventory Movement History V1

The project owner approved this limited D07/D12 projection under the existing MANAGER Reports policy. No `INVENTORY_LEDGER_READ` grant or migration is required. Other drill-down and projection decisions remain pending.

The report returns only `sku`, `productName`, `movementType`, `quantityDelta` (a signed decimal string), and `occurredAt` (an ISO 8601 UTC timestamp). It reads existing ledger entries joined to the current Product name and SKU. The response excludes operator, customer and source IDs, notes, and resulting balances. An empty page means there are no recorded entries matching the request. Balances and Product creation do not generate history.

Optional `q` matches the Product name or SKU (literal substring, up to 200 characters). Optional `type` accepts the existing `PURCHASE_IN`, `SALE_OUT`, `RETURN_IN`, `ADJUSTMENT_IN`, `ADJUSTMENT_OUT` and `SALE_CANCEL_IN` values. `fromDate` and `toDate` are inclusive Vietnam calendar dates (`YYYY-MM-DD`, `Asia/Ho_Chi_Minh`). Either may be omitted. The server converts the start and the start of the day after the end date to UTC for the query. Invalid dates, inverted ranges and unknown types return `400 VALIDATION_ERROR`.

Paging is zero-based with size 1–100 (default 20) and the standard `items/page/size/totalElements/totalPages` fields. Results are ordered by occurrence time descending, then ledger ID descending. The ledger ID stays internal. The page and count share a repeatable-read database snapshot.

## Revenue and sales quantities V1

`GET /api/v1/reports/revenue?fromDate=YYYY-MM-DD&toDate=YYYY-MM-DD&page=0&size=20` is disabled by default. The preview switch is `csm.revenue-reports.enabled`. Before release, confirm P07, verify the Sales/Returns providers on the integrated build and verify the actual grants. The endpoint requires MANAGER with both `REPORT_REVENUE_READ` and `REPORT_SALES_READ`. The Reports screen displays the date form when the server advertises both grants.

Both dates are required and inclusive in the Vietnam business calendar. The P07 working assumption converts them to UTC `[start, end)`. The response has standard P05 pagination plus `summary` with `grossRevenue`, `returnValue`, `netRevenue`, `quantitySold`, `quantityReturned`, and `netQuantity`, all exact decimal strings. Invalid dates or paging return 400. Product rows are grouped by product ID, use the current SKU and name, and sort by SKU then ID. Items include sold, returned and net quantities as strings. A return-only period may have negative net values.

Revenue uses COMPLETED orders by `completed_at`. Return value uses CONFIRMED returns linked to COMPLETED orders by `confirmed_at`, counting quantity returned even if nothing was restocked. If any confirmed return in the selected period contains a line from a different order, the endpoint returns `409 BUSINESS_CONFLICT`. Aggregate queries use a repeatable-read snapshot and keep order totals separate from line totals. Refunds are not deducted again. Internal cash reconciliation uses RECORDED payments by `paid_at` and refund events by `refunded_at`. It is separate from revenue and is not exposed by this API. Outstanding amounts remain in the per-order Payment summary.

## TV2 handoff and deferred metrics

| Pending reports | Readiness prerequisite |
|---|---|
| Net revenue, units sold and units returned | `DEP-008`, `SAL-001/002`, `PAY-001/002` and `RET-001`. The projection and UI can be verified against isolated fixtures. Release still requires provider reconciliation, P07 and runtime grants. |
| Ledger population | TV2 workflows supply the recorded movements. Current balances, low-stock reporting and the movement report read existing data independently. |

TV2 owns the source workflows and data reconciliation. TV1 owns the report projection, authorization and UI. Profit, bulk export and transaction drill-down are outside this delivery.

## Verification

`ReportsOverviewIT` uses disposable MySQL 8 with networking disabled. It validates the catalog and partner aggregates plus active-only inventory, threshold boundaries, missing balances, exact large quantities, deterministic pagination and unchanged source rows. `ReportsSecurityTest` uses the real HTTP filter chain to verify anonymous denial, missing grants, non-Manager denial, successful access and read-only routes. The frontend tests cover real API response handling through controlled fixtures, pending and empty states, retry, authorization and the mobile drawer.

The prior catalog and partner browser smoke ran against Spring Boot, Vite and disposable MySQL fixture data. At 1440px and 375px, Manager saw Product, Category, Supplier and Customer totals of 3, 3, 2 and 1 and categories in A, B, Z order. The mobile drawer and dark theme worked, and neither viewport had horizontal page overflow. Anonymous overview received HTTP 401. Admin received HTTP 403 and had no Reports navigation entry.
