package com.computerstore.computer_store_backend.reports;

import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class RevenuePeriodTest {
    @Test void vietnamDatesConvertToAnInclusiveStartAndExclusiveEndInUtc() {
        var period = RevenuePeriod.parse("2026-12-01", "2026-12-02");
        assertEquals(LocalDateTime.parse("2026-11-30T17:00"), period.startUtc());
        assertEquals(LocalDateTime.parse("2026-12-02T17:00"), period.endUtc());
    }

    @ParameterizedTest @ValueSource(strings = {"", "2026-02-30", "2026-12-1", "2026-12-03", "1000-01-01"})
    void rejectsMalformedReversedOrUnrepresentableRanges(String from) {
        var failure = assertThrows(BusinessException.class, () -> RevenuePeriod.parse(from, "2026-12-02"));
        assertEquals(ErrorCode.VALIDATION_ERROR, failure.code());
    }
}
