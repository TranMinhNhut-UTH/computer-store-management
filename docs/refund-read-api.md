# Refund read API — Final V1

Feature gate `csm.payment.enabled=true` (default false), cookie session, REFUND_READ và document scope trên server.

- `GET /api/v1/sales-orders/{id}/refunds`: Manager xem mọi khoản hoàn của đơn. Sales chỉ own-order; cancellation refunds được thấy, return refunds lọc theo creator của return là chính Sales đó.
- `GET /api/v1/sales-orders/{id}/returns/{returnId}/refunds`: Manager cross-order/return; Sales phải sở hữu cả order và return. Return không thuộc order trả 404; foreign owner trả 403. Không dựa query/body actor do client khai báo.

Optional `page=0&size=20`, max100; invalid 400, stable ID ascending. Response `{items,page,size,totalElements,totalPages}`. Mỗi item chỉ `refundNo,amount,method,refundedAt,orderId,orderNo,paymentNo,returnId,returnNo`. ID/amount decimal strings; timestamp UTC Instant, UI hiển thị Việt Nam. Method CASH/BANK_TRANSFER/CARD. Không reason, account, contact, refundedBy, password hay số dư/aggregate khác.

Anonymous401, Admin/Warehouse403. Không tạo/mutate refund độc lập, không sửa Payment/Refund writer hoặc aggregates. UI read panel trong Sales detail và Return detail, không fetch khi thiếu REFUND_READ; error/loading/empty/page states và stale-request abort. Counts đã lọc scope, không lộ số dòng return của người khác.
