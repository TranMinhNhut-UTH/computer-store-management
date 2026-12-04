package com.computerstore.computer_store_backend.reports;

import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

record RevenuePeriod(LocalDateTime startUtc, LocalDateTime endUtc) {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    // P07 working assumption: inclusive Vietnamese calendar dates, exclusive UTC upper bound.
    static RevenuePeriod parse(String from, String through) {
        try {
            if (from == null || through == null || !from.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    || !through.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid();
            var first = LocalDate.parse(from);
            var last = LocalDate.parse(through);
            if (first.isAfter(last)) throw invalid();
            var start = utc(first);
            var end = utc(last.plusDays(1));
            if (start.getYear() < 1000 || end.getYear() > 9999) throw invalid();
            return new RevenuePeriod(start, end);
        } catch (DateTimeParseException error) {
            throw invalid();
        }
    }

    private static LocalDateTime utc(LocalDate date) {
        return date.atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid revenue report period.");
    }
}
