# Sales Return API V1 — TV2

Returns are created against a completed, fully paid Sales order. Sales Staff may read and operate only on returns for orders and returns they created; Manager may read and operate cross-order. Only Manager may confirm. Every route requires an authenticated employee and the matching database permission; writes require CSRF.

| Method and path | Permission | Result |
|---|---|---|
| GET `/api/v1/sales-orders/{orderId}/returns` | `RETURN_READ` | Read returns for an in-scope order |
| GET `/api/v1/sales-orders/{orderId}/returns/{returnId}` | `RETURN_READ` | Read one in-scope return |
| POST `/api/v1/sales-orders/{orderId}/returns` | `RETURN_CREATE` | Create a DRAFT; body `{ "reason": "..." }`; returns 201 |
| PUT `/api/v1/sales-orders/{orderId}/returns/{returnId}` | `RETURN_UPDATE` | Change the DRAFT reason |
| POST `/api/v1/sales-orders/{orderId}/returns/{returnId}/items` | `RETURN_UPDATE` | Add a source line |
| PUT `/api/v1/sales-orders/{orderId}/returns/{returnId}/items/{itemId}` | `RETURN_UPDATE` | Change a DRAFT source line |
| DELETE `/api/v1/sales-orders/{orderId}/returns/{returnId}/items/{itemId}` | `RETURN_UPDATE` | Remove a DRAFT line |
| POST `/api/v1/sales-orders/{orderId}/returns/{returnId}/cancel` | `RETURN_CANCEL` | Cancel a DRAFT; body `{ "reason": "..." }` |
| POST `/api/v1/sales-orders/{orderId}/returns/{returnId}/confirm` | `RETURN_CONFIRM` | Confirm, refund and restock atomically |

Item writes accept only `{ "salesOrderItemId": "...", "quantity": "...", "restockQuantity": "..." }`. IDs and quantities are decimal strings; quantity must be positive, restock quantity may be zero but cannot exceed quantity. Unknown fields, client refund prices, totals and refund allocations are rejected. The server snapshots the original Sales line's unit price and computes line/return totals.

The response contains the return and source-order identifiers, status, reason, return lines, server-calculated total, actor/time audit fields, and `allowedActions`. Each line includes the original item and product identity, sold and previously returned quantity, current return/restock quantities, snapshot refund price and line total. Amounts and quantities are decimal strings. The response exposes no payment instrument or customer contact data.

Eligible orders must be `COMPLETED`, fully paid after confirmed returns/refunds, and within the approved P07 window: the completion date in `Asia/Ho_Chi_Minh` is day 1; returns are blocked starting 00:00 on calendar day 8. Active DRAFT and CONFIRMED returns reserve source quantities; a line cannot return more than the sold quantity after these reservations.

Confirmation locks the order and return, validates state, P07, paid balance and all source quantities before writes, then allocates the server-computed refund across original recorded payments. A positive refund requires both `RETURN_CONFIRM` and `REFUND_CREATE`; zero value still requires authorization/state/scope but creates no refund event. Only the requested restock quantity creates `RETURN_IN` movements. Refund, movement, balance, audit and CONFIRMED state share one READ_COMMITTED transaction; any failure rolls all of them back. A repeated confirmation returns 409 and makes no additional refund or movement.

Expected errors use the shared ProblemDetail contract: 400 invalid input, 401 unauthenticated, 403 missing permission or out-of-scope document, 404 missing order/return/item, and 409 ineligible order, expired P07, exhausted return quantity, invalid state, or payment/stock conflict. Disposable-MySQL acceptance is local evidence only; target-DB grants, controlled rollout and runtime smoke remain separate release gates.
