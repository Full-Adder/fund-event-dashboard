package com.fund.dashboard.statusconfig;

import com.fund.dashboard.statusconfig.entity.SysConfig;
import com.fund.dashboard.statusconfig.mapper.SysConfigMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 运行时阈值/保留期等参数读取（sys_configs，直读 MySQL，不做 Redis 缓存与版本控制）。 */
@Service
public class ConfigService {

    private static final Logger log = LoggerFactory.getLogger(ConfigService.class);

    private final SysConfigMapper sysConfigMapper;

    public ConfigService(SysConfigMapper sysConfigMapper) {
        this.sysConfigMapper = sysConfigMapper;
    }

    public long getLong(String key, long defaultValue) {
        try {
            SysConfig config = sysConfigMapper.selectByConfigKey(key);
            if (config == null || config.getConfigValue() == null || config.getConfigValue().isBlank()) {
                return defaultValue;
            }
            return Long.parseLong(config.getConfigValue().trim());
        } catch (Exception ex) {
            log.warn("读取配置 {} 失败，使用默认值 {}", key, defaultValue, ex);
            return defaultValue;
        }
    }
}
