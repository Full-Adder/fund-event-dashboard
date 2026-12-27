package com.fund.dashboard.position;

import com.fund.dashboard.position.ShareLedgerCalculator.LedgerResult;
import com.fund.dashboard.position.ShareLedgerCalculator.ShareMove;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShareLedgerCalculatorTest {

    private static final LocalDateTime T1 = LocalDateTime.of(2026, 12, 27, 10, 0, 0);
    private static final LocalDateTime T2 = T1.plusSeconds(10);
    private static final LocalDateTime T3 = T1.plusSeconds(20);

    private static ShareMove move(LocalDateTime time, String id, String direction, String shares) {
        return new ShareMove(time, id, direction, new BigDecimal(shares));
    }

    @Test
    void buysAndSellsAreFoldedByEventTimeRegardlessOfListOrder() {
        LedgerResult result = ShareLedgerCalculator.calculate(List.of(
                move(T2, "e2", "SELL", "30.00"),
                move(T1, "e1", "BUY", "100.00"),
                move(T3, "e3", "BUY", "50.00")));
        assertThat(result.shares()).isEqualByComparingTo("120.00");
        assertThat(result.pendingSellCount()).isZero();
        assertThat(result.oldestPendingAt()).isNull();
    }

    @Test
    void sellBeforeBuyIsPendingAndNotAppliedUntilEnoughSharesArrive() {
        LedgerResult pending = ShareLedgerCalculator.calculate(List.of(
                move(T2, "sell-1", "SELL", "50.00"),
                move(T1, "buy-1", "BUY", "20.00")));
        assertThat(pending.shares()).isEqualByComparingTo("20.00");
        assertThat(pending.pendingSellCount()).isEqualTo(1);
        assertThat(pending.oldestPendingAt()).isEqualTo(T2);

        LedgerResult recovered = ShareLedgerCalculator.calculate(List.of(
                move(T2, "sell-1", "SELL", "50.00"),
                move(T1, "buy-1", "BUY", "20.00"),
                move(T3, "buy-2", "BUY", "100.00")));
        assertThat(recovered.shares()).isEqualByComparingTo("70.00");
        assertThat(recovered.pendingSellCount()).isZero();
        assertThat(recovered.oldestPendingAt()).isNull();
    }

    @Test
    void pendingSellsAreRetriedInEventOrderAndOnlyThoseThatFitApply() {
        // 卖出 120 与 50 共 170，买入 100：先重试 120（不足继续挂起），再重试 50（可覆盖，生效）→ 余额 50，仍挂起 1 笔（120）
        LedgerResult result = ShareLedgerCalculator.calculate(List.of(
                move(T1, "sell-1", "SELL", "120.00"),
                move(T2, "sell-2", "SELL", "50.00"),
                move(T3, "buy-1", "BUY", "100.00")));
        assertThat(result.shares()).isEqualByComparingTo("50.00");
        assertThat(result.pendingSellCount()).isEqualTo(1);
        assertThat(result.oldestPendingAt()).isEqualTo(T1);
    }

    @Test
    void neverProducesNegativeSharesAndSellAllLeavesZero() {
        LedgerResult result = ShareLedgerCalculator.calculate(List.of(
                move(T1, "buy-1", "BUY", "100.00"),
                move(T2, "sell-1", "SELL", "100.00"),
                move(T2.plusSeconds(1), "sell-2", "SELL", "1.00")));
        assertThat(result.shares()).isEqualByComparingTo("0.00");
        assertThat(result.pendingSellCount()).isEqualTo(1);
    }
}
