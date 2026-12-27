package com.fund.dashboard.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fund.dashboard.config.CacheProperties;
import com.fund.dashboard.dashboard.dto.UserSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** 看板缓存：用户快照（不含持仓金额）+ 最新净值 Hash。Redis 为可重建缓存，异常时返回 null 让调用方回源 MySQL。 */
@Service
public class DashboardCacheService {

    private static final Logger log = LoggerFactory.getLogger(DashboardCacheService.class);
    public static final String USER_KEY_PREFIX = "fund:dash:v1:user:";
    public static final String NAV_KEY = "fund:nav:v1:latest";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final CacheProperties cacheProperties;

    public DashboardCacheService(StringRedisTemplate redis, ObjectMapper objectMapper, CacheProperties cacheProperties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.cacheProperties = cacheProperties;
    }

    public UserSnapshot getUserSnapshot(String userId) {
        try {
            String json = redis.opsForValue().get(USER_KEY_PREFIX + userId);
            if (json == null || json.isBlank()) {
                return null;
            }
            return objectMapper.readValue(json, UserSnapshot.class);
        } catch (Exception ex) {
            log.warn("读取用户看板缓存失败，回源 MySQL: userId={}, reason={}", userId, ex.getMessage());
            return null;
        }
    }

    public void putUserSnapshot(String userId, UserSnapshot snapshot) {
        try {
            redis.opsForValue().set(USER_KEY_PREFIX + userId, objectMapper.writeValueAsString(snapshot),
                    Duration.ofSeconds(cacheProperties.getUserSnapshotTtlSeconds()));
        } catch (Exception ex) {
            log.warn("写入用户看板缓存失败: userId={}, reason={}", userId, ex.getMessage());
        }
    }

    public void evictUser(String userId) {
        try {
            redis.delete(USER_KEY_PREFIX + userId);
        } catch (Exception ex) {
            log.warn("失效用户看板缓存失败: userId={}, reason={}", userId, ex.getMessage());
        }
    }

    public NavCacheEntry getLatestNav(String productCode) {
        try {
            Object value = redis.opsForHash().get(NAV_KEY, productCode);
            if (value == null) {
                return null;
            }
            return objectMapper.readValue(value.toString(), NavCacheEntry.class);
        } catch (Exception ex) {
            log.warn("读取最新净值缓存失败，回源 MySQL: productCode={}, reason={}", productCode, ex.getMessage());
            return null;
        }
    }

    public void putLatestNav(NavCacheEntry entry) {
        try {
            redis.opsForHash().put(NAV_KEY, entry.productCode(), objectMapper.writeValueAsString(entry));
        } catch (Exception ex) {
            log.warn("写入最新净值缓存失败: productCode={}, reason={}", entry.productCode(), ex.getMessage());
        }
    }

    public record NavCacheEntry(String productCode, String nav, String navTime, String latestEventId) {
    }
}
