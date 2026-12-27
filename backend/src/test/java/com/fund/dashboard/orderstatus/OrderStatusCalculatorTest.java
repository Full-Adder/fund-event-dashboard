package com.fund.dashboard.orderstatus;

import com.fund.dashboard.orderstatus.OrderStatusCalculator.FoldResult;
import com.fund.dashboard.orderstatus.OrderStatusCalculator.StatusMove;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusCalculatorTest {

    private static final Set<String> KNOWN = Set.of("PURCHASE", "PAYING", "PAY_SUCCESS", "BUY_CONFIRMED", "SELLING",
            "SELL_CONFIRMED", "ARRIVED", "CANCELLED", "CLOSED", "PAY_FAILED", "REFUNDED");
    private static final Set<String> BUY_PAIRS = Set.of("START->PURCHASE", "PURCHASE->PAYING", "PAYING->PAY_SUCCESS",
            "PAY_SUCCESS->BUY_CONFIRMED", "PURCHASE->CANCELLED", "PURCHASE->CLOSED", "PAYING->PAY_FAILED",
            "PAYING->CLOSED", "PAY_SUCCESS->REFUNDED", "BUY_CONFIRMED->REFUNDED", "PAY_FAILED->PAYING",
            "PAY_FAILED->CLOSED");
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 27, 10, 0, 0);

    private static StatusMove move(int seconds, String id, String toStatus) {
        return new StatusMove(T0.plusSeconds(seconds), id, toStatus);
    }

    @Test
    void foldsOutOfOrderListByEventTimeAndEventId() {
        FoldResult result = OrderStatusCalculator.fold("BUY", List.of(move(30, "e4", "BUY_CONFIRMED"),
                move(10, "e2", "PAYING"), move(40, "e5", "REFUNDED"), move(0, "e1", "PURCHASE"),
                move(20, "e3", "PAY_SUCCESS")), KNOWN, BUY_PAIRS);
        assertThat(result.applied()).isTrue();
        assertThat(result.waiting()).isFalse();
        assertThat(result.statusCode()).isEqualTo("REFUNDED");
        assertThat(result.effectiveAt()).isEqualTo(T0.plusSeconds(40));
    }

    @Test
    void missingIntermediateStatePausesFoldAndResumesWhenFilled() {
        FoldResult waiting = OrderStatusCalculator.fold("BUY",
                List.of(move(0, "e1", "PURCHASE"), move(20, "e3", "PAY_SUCCESS")), KNOWN, BUY_PAIRS);
        assertThat(waiting.applied()).isTrue();
        assertThat(waiting.statusCode()).isEqualTo("PURCHASE");
        assertThat(waiting.waiting()).isTrue();
        assertThat(waiting.waitingSince()).isEqualTo(T0.plusSeconds(20));

        FoldResult resumed = OrderStatusCalculator.fold("BUY",
                List.of(move(0, "e1", "PURCHASE"), move(10, "e2", "PAYING"), move(20, "e3", "PAY_SUCCESS")),
                KNOWN, BUY_PAIRS);
        assertThat(resumed.waiting()).isFalse();
        assertThat(resumed.statusCode()).isEqualTo("PAY_SUCCESS");
    }

    @Test
    void abnormalStatesCanRecoverAccordingToTransitions() {
        FoldResult buy = OrderStatusCalculator.fold("BUY", List.of(move(0, "e1", "PURCHASE"),
                move(10, "e2", "PAYING"), move(20, "e3", "PAY_FAILED"), move(30, "e4", "PAYING"),
                move(40, "e5", "PAY_SUCCESS")), KNOWN, BUY_PAIRS);
        assertThat(buy.waiting()).isFalse();
        assertThat(buy.statusCode()).isEqualTo("PAY_SUCCESS");

        FoldResult cancelled = OrderStatusCalculator.fold("BUY", List.of(move(0, "e1", "PURCHASE"),
                move(10, "e2", "CANCELLED"), move(20, "e3", "PAYING")), KNOWN, BUY_PAIRS);
        assertThat(cancelled.statusCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.waiting()).isTrue();
        assertThat(cancelled.waitingSince()).isEqualTo(T0.plusSeconds(20));
    }

    @Test
    void unknownStatusIsAcceptedAndDisplayed() {
        FoldResult unknownFirst = OrderStatusCalculator.fold("BUY", List.of(move(0, "e1", "WAIT_SHARE_CONFIRM")),
                KNOWN, BUY_PAIRS);
        assertThat(unknownFirst.applied()).isTrue();
        assertThat(unknownFirst.statusCode()).isEqualTo("WAIT_SHARE_CONFIRM");
        assertThat(unknownFirst.waiting()).isFalse();

        FoldResult afterUnknown = OrderStatusCalculator.fold("BUY", List.of(move(0, "e1", "WAIT_SHARE_CONFIRM"),
                move(10, "e2", "PAY_SUCCESS")), KNOWN, BUY_PAIRS);
        assertThat(afterUnknown.statusCode()).isEqualTo("PAY_SUCCESS");
        assertThat(afterUnknown.waiting()).isFalse();
    }

    @Test
    void firstEventWithoutValidStartTransitionIsNotApplied() {
        FoldResult result = OrderStatusCalculator.fold("BUY", List.of(move(0, "e1", "PAY_SUCCESS")), KNOWN, BUY_PAIRS);
        assertThat(result.applied()).isFalse();
        assertThat(result.waiting()).isTrue();
        assertThat(result.waitingSince()).isEqualTo(T0);
    }
}
