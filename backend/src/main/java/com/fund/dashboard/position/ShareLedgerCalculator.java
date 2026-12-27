package com.fund.dashboard.position;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * 份额持仓的确定性折叠：按 (eventTime, eventId) 升序处理增量。
 * 卖出份额不足时挂起；后续买入入账后按发生顺序逐一重试挂起的卖出（能覆盖则生效，否则继续挂起）。
 */
public final class ShareLedgerCalculator {

    public record ShareMove(LocalDateTime eventTime, String eventId, String direction, BigDecimal shares) {
    }

    public record LedgerResult(BigDecimal shares, int pendingSellCount, LocalDateTime oldestPendingAt) {
    }

    private ShareLedgerCalculator() {
    }

    public static LedgerResult calculate(List<ShareMove> moves) {
        List<ShareMove> sorted = new ArrayList<>(moves);
        sorted.sort(Comparator.comparing(ShareMove::eventTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ShareMove::eventId, Comparator.nullsLast(Comparator.naturalOrder())));
        BigDecimal shares = BigDecimal.ZERO;
        List<ShareMove> pending = new ArrayList<>();
        for (ShareMove move : sorted) {
            BigDecimal amount = move.shares().setScale(2, RoundingMode.UNNECESSARY);
            if ("BUY".equals(move.direction())) {
                shares = shares.add(amount);
                Iterator<ShareMove> iterator = pending.iterator();
                while (iterator.hasNext()) {
                    ShareMove pendingSell = iterator.next();
                    BigDecimal pendingAmount = pendingSell.shares().setScale(2, RoundingMode.UNNECESSARY);
                    if (shares.compareTo(pendingAmount) >= 0) {
                        shares = shares.subtract(pendingAmount);
                        iterator.remove();
                    }
                }
            } else if ("SELL".equals(move.direction())) {
                if (shares.compareTo(amount) >= 0) {
                    shares = shares.subtract(amount);
                } else {
                    pending.add(move);
                }
            }
        }
        LocalDateTime oldestPendingAt = pending.isEmpty() ? null : pending.get(0).eventTime();
        return new LedgerResult(shares.setScale(2, RoundingMode.UNNECESSARY), pending.size(), oldestPendingAt);
    }
}
