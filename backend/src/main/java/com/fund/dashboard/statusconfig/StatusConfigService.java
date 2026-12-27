package com.fund.dashboard.statusconfig;

import com.fund.dashboard.statusconfig.entity.StatusDef;
import com.fund.dashboard.statusconfig.entity.StatusTransition;
import com.fund.dashboard.statusconfig.mapper.StatusDefMapper;
import com.fund.dashboard.statusconfig.mapper.StatusTransitionMapper;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 状态字典与流转规则的进程内只读快照（懒加载）。配置变更通过迁移脚本/运维 SQL 留痕，重启或调用 refresh 后生效。
 */
@Service
public class StatusConfigService {

    private final StatusDefMapper statusDefMapper;
    private final StatusTransitionMapper statusTransitionMapper;
    private volatile Snapshot snapshot;

    public StatusConfigService(StatusDefMapper statusDefMapper, StatusTransitionMapper statusTransitionMapper) {
        this.statusDefMapper = statusDefMapper;
        this.statusTransitionMapper = statusTransitionMapper;
    }

    public void refresh() {
        this.snapshot = load();
    }

    public Set<String> knownStatusCodes() {
        return snapshot().knownStatusCodes();
    }

    public String statusName(String statusCode) {
        if (statusCode == null) {
            return null;
        }
        return snapshot().names().getOrDefault(statusCode, statusCode);
    }

    public Set<String> transitionPairs(String orderType) {
        return snapshot().pairs().getOrDefault(orderType, Set.of());
    }

    private Snapshot snapshot() {
        Snapshot local = snapshot;
        if (local == null) {
            synchronized (this) {
                local = snapshot;
                if (local == null) {
                    local = load();
                    snapshot = local;
                }
            }
        }
        return local;
    }

    private Snapshot load() {
        List<StatusDef> defs = statusDefMapper.selectAllOrdered();
        Set<String> known = new HashSet<>();
        Map<String, String> names = new HashMap<>();
        for (StatusDef def : defs) {
            known.add(def.getStatusCode());
            names.put(def.getStatusCode(), def.getStatusName());
        }
        Map<String, Set<String>> pairs = new HashMap<>();
        for (StatusTransition transition : statusTransitionMapper.selectAllTransitions()) {
            pairs.computeIfAbsent(transition.getOrderType(), key -> new HashSet<>())
                    .add(transition.getFromStatus() + "->" + transition.getToStatus());
        }
        Map<String, Set<String>> immutablePairs = new HashMap<>();
        pairs.forEach((key, value) -> immutablePairs.put(key, Set.copyOf(value)));
        return new Snapshot(Set.copyOf(known), Map.copyOf(names), Map.copyOf(immutablePairs));
    }

    private record Snapshot(Set<String> knownStatusCodes, Map<String, String> names, Map<String, Set<String>> pairs) {
    }
}
