# Sales Order API V1 — TV2

The Sales Staff workflow creates and edits DRAFT orders, then confirms them with an atomic stock-out. All endpoints require an authenticated employee, the matching server-side permission, and CSRF for writes. Under the approved policy, Sales Staff may read and operate only on their own orders; Manager may read/search all orders and complete or cancel any eligible order. DRAFT create/update/confirm remain Sales Staff own-order operations.

| Method and path | Permission | Result |
|---|---|---|
| GET `/api/v1/sales-orders` | `SALE_READ` | Sales Staff: own orders; Manager: all orders; paginated with optional `status`, `from`, and `to` filters |
| GET `/api/v1/sales-orders/{id}` | `SALE_READ` | Sales Staff: own order; Manager: any order |
| POST `/api/v1/sales-orders` | `SALE_CREATE` | Create DRAFT; optional `customerId` and `notes`; walk-in sale omits customer |
| PUT `/api/v1/sales-orders/{id}` | `SALE_UPDATE` | Set customer (null for walk-in) and notes on own DRAFT |
| POST `/api/v1/sales-orders/{id}/items` | `SALE_UPDATE` | Add one product and positive integer quantity |
| PUT `/api/v1/sales-orders/{id}/items/{itemId}` | `SALE_UPDATE` | Change product/quantity on own DRAFT |
| DELETE `/api/v1/sales-orders/{id}/items/{itemId}` | `SALE_UPDATE` | Remove a line from own DRAFT |
| POST `/api/v1/sales-orders/{id}/confirm` | `SALE_CONFIRM` | Confirm a non-empty DRAFT and atomically stock out all lines |
| POST `/api/v1/sales-orders/{id}/complete` | `SALE_COMPLETE` | Record physical handover on a CONFIRMED order; Manager may act cross-order, Sales Staff only on own order |
| POST `/api/v1/sales-orders/{id}/cancel` | `SALE_CANCEL` | Cancel DRAFT without stock movement; cancel CONFIRMED before handover, refund any positive remaining paid balance and reverse stock atomically |

Identifiers, quantities, VND amounts, and totals are decimal strings in JSON. A product can appear once per order. The server chooses product prices; client-supplied prices are rejected. DRAFT line prices are provisional and refreshed from the locked active Product rows at confirmation. Confirmation locks the order first, then Product rows and Inventory rows in increasing product ID order; it checks active products and available stock for the whole order before writing any movement. The order transition, snapshots, balance updates, and `SALE_OUT` ledger rows share one transaction.

An optional customer must exist and be active; `CustomerService.requireActiveForSale` validates the current DB state while holding its lock in the Sales write transaction. Null customer is a supported walk-in flow. Unknown request fields and invalid identifiers/quantities are rejected. Expected errors use the shared ProblemDetail contract: 400 invalid input, 401 unauthenticated, 403 missing permission/CSRF or an order outside the current user's scope, 404 missing resource, and 409 invalid state, inactive reference, or insufficient/locked inventory.

Cancellation requires `{ "reason": "..." }`. DRAFT cancellation records actor/time/reason without inventory movement. CONFIRMED cancellation locks the order, refunds every remaining recorded payment through the shared RefundService when the server-calculated amount is positive, reverses every original `SALE_OUT`, and changes order state in one READ_COMMITTED transaction; incomplete stock-out ledger or any permission/stocktake/refund failure aborts all changes. A zero refund does not require `REFUND_CREATE`. COMPLETED and already-cancelled orders cannot be cancelled. Completion records handover actor/time independent of payment status. Both transitions use server-side permission and document-scope checks; refund authorization is enforced by RefundService.

Transition endpoints return the updated order with an empty `allowedActions` list; clients can refresh the Sales list/detail view after the transition. Runtime permission rollout and live Sales smoke remain subject to the gates in `release-tracker.md`.

Completed orders may have Returns under the approved role/scope policy; see the [Sales Return API](sales-return-api.md).
