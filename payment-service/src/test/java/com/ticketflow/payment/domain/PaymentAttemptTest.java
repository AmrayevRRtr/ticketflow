package com.ticketflow.payment.domain;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentAttemptTest {

    @Test
    void anAttemptIsEitherApprovedOrHasAReason() {
        Instant now = Instant.now();
        assertThatIllegalArgumentException().isThrownBy(() -> new PaymentAttempt(1, true, FailureReason.CARD_DECLINED, now));
        assertThatIllegalArgumentException().isThrownBy(() -> new PaymentAttempt(1, false, null, now));
        assertThatIllegalArgumentException().isThrownBy(() -> new PaymentAttempt(0, true, null, now));
    }
}
