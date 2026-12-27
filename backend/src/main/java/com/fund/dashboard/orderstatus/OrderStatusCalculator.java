package com.fund.dashboard.orderstatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 订单状态的确定性折叠：按 (eventTime, eventId) 升序回放；流转是否合法由配置（status_transitions）决定。
 * 未知状态码按需求 R-13 原样接受并展示；若当前状态未知则不对后续流转做校验。
 * 遇到无法解释的跳变即停止折叠并标记等待（保留最近生效状态）。
 */
public final class OrderStatusCalculator {

    public record StatusMove(LocalDateTime eventTime, String eventId, String toStatus) {
    }

    public record FoldResult(String statusCode, LocalDateTime effectiveAt, boolean waiting, LocalDateTime waitingSince,
                             boolean applied) {
    }

    private OrderStatusCalculator() {
    }

    public static FoldResult fold(String orderType, List<StatusMove> moves, Set<String> knownStatuses,
                                  Set<String> allowedPairs) {
        List<StatusMove> sorted = new ArrayList<>(moves);
        sorted.sort(Comparator.comparing(StatusMove::eventTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StatusMove::eventId, Comparator.nullsLast(Comparator.naturalOrder())));
        String current = "START";
        boolean applied = false;
        LocalDateTime effectiveAt = null;
        boolean waiting = false;
        LocalDateTime waitingSince = null;
        for (StatusMove move : sorted) {
            String toStatus = move.toStatus();
            boolean toKnown = knownStatuses.contains(toStatus);
            boolean currentKnown = knownStatuses.contains(current);
            if (!toKnown) {
                current = toStatus;
                applied = true;
                effectiveAt = move.eventTime();
                waiting = false;
                waitingSince = null;
                continue;
            }
            if (applied && !currentKnown) {
                current = toStatus;
                effectiveAt = move.eventTime();
                waiting = false;
                waitingSince = null;
                continue;
            }
            if (current.equals(toStatus)) {
                // 同一状态的重复变化通知：幂等忽略，不改变最近生效时间
                continue;
            }
            if (allowedPairs.contains(current + "->" + toStatus)) {
                current = toStatus;
                applied = true;
                effectiveAt = move.eventTime();
                waiting = false;
                waitingSince = null;
            } else {
                waiting = true;
                waitingSince = move.eventTime();
                break;
            }
        }
        return new FoldResult(applied ? current : "START", effectiveAt, waiting, waitingSince, applied);
    }
}
