package com.fund.dashboard.dashboard;

import com.fund.dashboard.common.TimeUtil;
import com.fund.dashboard.common.Validators;
import com.fund.dashboard.dashboard.DashboardCacheService.NavCacheEntry;
import com.fund.dashboard.dashboard.dto.DashboardData;
import com.fund.dashboard.dashboard.dto.HoldingSnapshot;
import com.fund.dashboard.dashboard.dto.HoldingView;
import com.fund.dashboard.dashboard.dto.OrderView;
import com.fund.dashboard.dashboard.dto.UserSnapshot;
import com.fund.dashboard.dashboard.entity.UserDashboard;
import com.fund.dashboard.dashboard.mapper.UserDashboardMapper;
import com.fund.dashboard.orderstatus.entity.OrderEntity;
import com.fund.dashboard.orderstatus.mapper.OrderMapper;
import com.fund.dashboard.position.entity.Holding;
import com.fund.dashboard.position.mapper.HoldingMapper;
import com.fund.dashboard.nav.entity.ProductNav;
import com.fund.dashboard.nav.mapper.ProductNavMapper;
import com.fund.dashboard.statusconfig.StatusConfigService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Service
public class DashboardQueryService {

    private final DashboardCacheService cacheService;
    private final OrderMapper orderMapper;
    private final HoldingMapper holdingMapper;
    private final ProductNavMapper productNavMapper;
    private final UserDashboardMapper userDashboardMapper;
    private final StatusConfigService statusConfigService;

    public DashboardQueryService(DashboardCacheService cacheService, OrderMapper orderMapper,
                                 HoldingMapper holdingMapper, ProductNavMapper productNavMapper,
                                 UserDashboardMapper userDashboardMapper, StatusConfigService statusConfigService) {
        this.cacheService = cacheService;
        this.orderMapper = orderMapper;
        this.holdingMapper = holdingMapper;
        this.productNavMapper = productNavMapper;
        this.userDashboardMapper = userDashboardMapper;
        this.statusConfigService = statusConfigService;
    }

    public DashboardData getDashboard(String userId) {
        Validators.requireId(userId, "userId");
        UserSnapshot snapshot = cacheService.getUserSnapshot(userId);
        if (snapshot == null) {
            snapshot = loadSnapshot(userId);
            // 只缓存存在数据的用户快照；未知用户/空看板不写占位缓存（避免空快照陈旧）
            if (!snapshot.recentOrders().isEmpty() || !snapshot.holdings().isEmpty()
                    || snapshot.dataUpdatedAt() != null) {
                cacheService.putUserSnapshot(userId, snapshot);
            }
        }
        List<HoldingView> holdings = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        for (HoldingSnapshot holding : snapshot.holdings()) {
            BigDecimal shares = new BigDecimal(holding.shares()).setScale(2, RoundingMode.UNNECESSARY);
            NavCacheEntry nav = resolveNav(holding.productCode());
            if (nav == null) {
                holdings.add(new HoldingView(holding.productCode(), shares.toPlainString(), null, null, false, null));
            } else {
                BigDecimal navValue = new BigDecimal(nav.nav()).setScale(4, RoundingMode.UNNECESSARY);
                BigDecimal amount = shares.multiply(navValue).setScale(2, RoundingMode.HALF_UP);
                total = total.add(amount);
                holdings.add(new HoldingView(holding.productCode(), shares.toPlainString(), navValue.toPlainString(),
                        nav.navTime(), true, amount.toPlainString()));
            }
        }
        return new DashboardData(userId, snapshot.recentOrders(), holdings, total.toPlainString(),
                snapshot.dataUpdatedAt());
    }

    private UserSnapshot loadSnapshot(String userId) {
        List<OrderView> orders = new ArrayList<>();
        for (OrderEntity order : orderMapper.selectRecentByUser(userId, 5)) {
            orders.add(new OrderView(order.getOrderId(), order.getOrderType(), order.getProductCode(),
                    order.getOrderAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                    order.getStatusCode(), statusConfigService.statusName(order.getStatusCode()),
                    TimeUtil.format(order.getStatusEffectiveAt())));
        }
        List<HoldingSnapshot> holdings = new ArrayList<>();
        for (Holding holding : holdingMapper.selectPositiveByUser(userId)) {
            holdings.add(new HoldingSnapshot(holding.getProductCode(),
                    holding.getShares().setScale(2, RoundingMode.UNNECESSARY).toPlainString()));
        }
        UserDashboard userDashboard = userDashboardMapper.selectByUserId(userId);
        String dataUpdatedAt = userDashboard == null ? null : TimeUtil.format(userDashboard.getDataUpdatedAt());
        return new UserSnapshot(userId, orders, holdings, dataUpdatedAt);
    }

    private NavCacheEntry resolveNav(String productCode) {
        NavCacheEntry cached = cacheService.getLatestNav(productCode);
        if (cached != null) {
            return cached;
        }
        ProductNav productNav = productNavMapper.selectByProductCode(productCode);
        if (productNav == null) {
            return null;
        }
        NavCacheEntry entry = new NavCacheEntry(productCode,
                productNav.getNav().setScale(4, RoundingMode.UNNECESSARY).toPlainString(),
                TimeUtil.format(productNav.getNavTime()), productNav.getLatestEventId());
        cacheService.putLatestNav(entry);
        return entry;
    }
}
