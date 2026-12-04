# Purchasing API V1

PUR-001/002 provides authenticated purchase drafts, detail/list queries, line editing and confirmation-driven stock-in. Each endpoint enforces the corresponding server-side permission; UI action hints do not grant access.

| Method and path | Permission | Success |
|---|---|---|
| GET `/api/v1/purchases` | `PURCHASE_READ` | 200 paged summaries |
| GET `/api/v1/purchases/{id}` | `PURCHASE_READ` | 200 detail |
| POST `/api/v1/purchases` | `PURCHASE_CREATE` | 201 draft with `Location` |
| PUT `/api/v1/purchases/{id}` | `PURCHASE_UPDATE` | 200 updated draft |
| POST `/api/v1/purchases/{id}/items` | `PURCHASE_UPDATE` | 200 updated draft |
| PUT `/api/v1/purchases/{id}/items/{itemId}` | `PURCHASE_UPDATE` | 200 updated draft |
| DELETE `/api/v1/purchases/{id}/items/{itemId}` | `PURCHASE_UPDATE` | 200 updated draft |
| POST `/api/v1/purchases/{id}/confirm` | `PURCHASE_CONFIRM` | 200 confirmed purchase |
| POST `/api/v1/purchases/{id}/cancel` | `PURCHASE_CANCEL` | 200 cancelled draft |

`WAREHOUSE_STAFF` performs draft and confirmation operations; `MANAGER` has read access only according to authorization matrix §4.4. Mutations require an authenticated session and CSRF token. Anonymous requests return 401; missing permission returns 403; invalid input returns 400; missing resources return 404; inactive references, invalid state transitions, duplicate product lines and empty confirmation return 409.

## Requests

Create and update accept `supplierId` as a positive decimal-string ID and optional `notes` (up to 1,000 Unicode code points). Supplier must be active. A draft starts with zero total and may be confirmed only after at least one valid line has been added.

Item create/update accepts `productId`, positive decimal-string `quantity`, and non-negative integer decimal-string `unitCost`. Product must be active and have an Inventory row. A product can appear once in a purchase. `lineTotal` is quantity multiplied by unit cost; purchase total is the sum of all lines. Amounts are exact integer VND strings, not floating-point numbers.

Cancel accepts a nonblank `reason` of up to 500 characters. Only DRAFT purchases can be edited, cancelled or confirmed. CONFIRMED and CANCELLED documents are immutable.

## List and response

List accepts optional `status` (`DRAFT`, `CONFIRMED`, `CANCELLED`), `from`, `to`, `page` (zero-based) and `size` (1–100, default 20). Times are UTC ISO local date-times; the range is `createdAt >= from` and `createdAt < to`. When both bounds are supplied, `from` must precede `to`. Results are ordered by `createdAt` ascending and ID ascending.

IDs, quantities and monetary amounts are JSON strings to preserve BIGINT/DECIMAL precision. Timestamps are UTC instants. A page response contains `items`, `page`, `size`, `totalElements`, `totalPages` and `allowedActions`. Detail responses contain supplier and creator/confirmation/cancellation snapshots, notes, line snapshots and `allowedActions`. The action list is an advisory projection of the signed-in user's grants; mutation endpoints independently authorize every request.

Confirmation locks the supplier before the purchase header, then locks product and inventory rows in ascending product ID order. The Purchasing path uses explicit native `SELECT ... FOR UPDATE` queries for purchase, product and inventory rows instead of Hibernate's generated alias-scoped locking clause, which is not accepted by MariaDB 10.4. It validates the draft and active references and calls `InventoryOperationsService.applyPurchaseIn` for every line in the same transaction as the CONFIRMED transition. A failure rolls back the document, balances and ledger entries together. A repeated or concurrent confirm cannot apply stock-in twice. Each ledger entry is `PURCHASE_IN`, references its purchase line and records the server actor and UTC time.

## Verification

`PurchaseServiceTest` covers draft normalization, supplier/inventory guards and amount validation. `PurchaseSecurityTest` covers authentication, CSRF and all five permission boundaries. `PurchaseWorkflowIT` exercises HTTP and database behavior on an owned disposable MySQL 8 instance, including draft/item flows, role boundaries, cancellation, confirmation, duplicate/concurrent confirmation and a forced second-line failure to verify transaction rollback. It is opt-in:

~~~powershell
Set-Location backend
.\mvnw.cmd '-Dtest=PurchaseWorkflowIT' '-Dcsm.mysql.home=C:\Program Files\MySQL\MySQL Server 8.0' test
~~~

The explicit row-lock SQL is also intended to support MariaDB 10.4 for the Purchasing flow. Run the same workflow against a separate disposable MariaDB 10.4 database before relying on that runtime; MySQL 8 integration tests do not establish MariaDB compatibility.

The test starts MySQL with networking disabled and uses a unique named pipe and disposable data directory. It does not connect to or alter the operator's application database.
