package com.computerstore.computer_store_backend.reports;

import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class RevenueReportRepository {
    private final JdbcTemplate jdbc;

    RevenueReportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    RevenueTotals revenue(RevenuePeriod period) {
        return jdbc.queryForObject("""
                SELECT
                    (SELECT COALESCE(SUM(o.total_amount), 0) FROM sales_order o
                     WHERE o.status = 'COMPLETED' AND o.completed_at >= ? AND o.completed_at < ?) AS gross,
                    (SELECT COALESCE(SUM(ri.quantity * ri.unit_refund_amount), 0)
                     FROM sales_return r JOIN sales_order o ON o.id = r.order_id
                     JOIN sales_return_item ri ON ri.return_id = r.id
                     JOIN sales_order_item si ON si.id = ri.sales_order_item_id AND si.order_id = o.id
                     WHERE o.status = 'COMPLETED' AND r.status = 'CONFIRMED'
                       AND r.confirmed_at >= ? AND r.confirmed_at < ?) AS returned,
                    EXISTS (SELECT 1 FROM sales_return r JOIN sales_order o ON o.id = r.order_id
                     JOIN sales_return_item ri ON ri.return_id = r.id
                     JOIN sales_order_item si ON si.id = ri.sales_order_item_id
                     WHERE o.status = 'COMPLETED' AND r.status = 'CONFIRMED'
                       AND r.confirmed_at >= ? AND r.confirmed_at < ? AND si.order_id <> r.order_id) AS invalid_return
                """, (rows, index) -> {
                    if (rows.getBoolean("invalid_return")) {
                        throw new BusinessException(ErrorCode.BUSINESS_CONFLICT,
                                "Revenue report contains return lines that do not match their sales order.");
                    }
                    return new RevenueTotals(rows.getBigDecimal("gross"), rows.getBigDecimal("returned"));
                }, period.startUtc(), period.endUtc(), period.startUtc(), period.endUtc(),
                period.startUtc(), period.endUtc());
    }

    // Internal DEP-008 reconciliation; cash events do not affect recognized revenue.
    CashTotals cash(RevenuePeriod period) {
        return jdbc.queryForObject("""
                SELECT
                    (SELECT COALESCE(SUM(amount), 0) FROM payment
                     WHERE status = 'RECORDED' AND paid_at >= ? AND paid_at < ?) AS collected,
                    (SELECT COALESCE(SUM(amount), 0) FROM payment_refund
                     WHERE refunded_at >= ? AND refunded_at < ?) AS refunded
                """, (rows, index) -> new CashTotals(rows.getBigDecimal("collected"), rows.getBigDecimal("refunded")),
                period.startUtc(), period.endUtc(), period.startUtc(), period.endUtc());
    }

    ProductPage productTotals(RevenuePeriod period, Pageable page) {
        return jdbc.query("""
                WITH movements AS (
                    SELECT si.product_id, si.quantity AS sold, 0 AS returned
                    FROM sales_order o JOIN sales_order_item si ON si.order_id = o.id
                    WHERE o.status = 'COMPLETED' AND o.completed_at >= ? AND o.completed_at < ?
                    UNION ALL
                    SELECT si.product_id, 0, ri.quantity
                    FROM sales_return r JOIN sales_order o ON o.id = r.order_id
                    JOIN sales_return_item ri ON ri.return_id = r.id
                    JOIN sales_order_item si ON si.id = ri.sales_order_item_id AND si.order_id = o.id
                    WHERE o.status = 'COMPLETED' AND r.status = 'CONFIRMED'
                      AND r.confirmed_at >= ? AND r.confirmed_at < ?
                ), grouped AS (
                    SELECT product_id, SUM(sold) AS sold, SUM(returned) AS returned
                    FROM movements GROUP BY product_id
                ), totals AS (
                    SELECT COUNT(*) AS count_products, COALESCE(SUM(sold), 0) AS sum_sold,
                        COALESCE(SUM(returned), 0) AS sum_returned FROM grouped
                ), items AS (
                    SELECT g.product_id, p.sku, p.name, g.sold, g.returned
                    FROM grouped g JOIN product p ON p.id = g.product_id
                    ORDER BY p.sku, g.product_id LIMIT ? OFFSET ?
                )
                SELECT t.count_products, t.sum_sold, t.sum_returned,
                    i.product_id, i.sku, i.name, i.sold, i.returned
                FROM totals t LEFT JOIN items i ON TRUE ORDER BY i.sku, i.product_id
                """, RevenueReportRepository::readProducts, period.startUtc(), period.endUtc(),
                period.startUtc(), period.endUtc(), page.getPageSize(), page.getOffset());
    }

    private static ProductPage readProducts(ResultSet rows) throws SQLException {
        rows.next(); // The totals aggregate always returns one row, even for an empty page.
        long count = rows.getLong("count_products");
        var sold = rows.getBigDecimal("sum_sold");
        var returned = rows.getBigDecimal("sum_returned");
        var products = new ArrayList<RevenueReport.ProductTotals>();
        do {
            String id = rows.getString("product_id");
            if (id == null) continue;
            var rowSold = rows.getBigDecimal("sold");
            var rowReturned = rows.getBigDecimal("returned");
            products.add(new RevenueReport.ProductTotals(id, rows.getString("sku"), rows.getString("name"),
                    rowSold.toPlainString(), rowReturned.toPlainString(), rowSold.subtract(rowReturned).toPlainString()));
        } while (rows.next());
        return new ProductPage(List.copyOf(products), count, sold, returned);
    }

    record RevenueTotals(BigDecimal gross, BigDecimal returned) {
        BigDecimal net() { return gross.subtract(returned); }
    }

    record CashTotals(BigDecimal collected, BigDecimal refunded) {
        BigDecimal net() { return collected.subtract(refunded); }
    }

    record ProductPage(List<RevenueReport.ProductTotals> items, long count, BigDecimal sold, BigDecimal returned) {}
}
