package com.fund.dashboard.common;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

public final class Validators {

    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9_.:-]{1,64}$");
    private static final Pattern STATUS_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{0,31}$");

    private Validators() {
    }

    public static String requireId(String value, String field) {
        if (value == null || value.isEmpty()) {
            throw BusinessException.invalidParam(field + " 不能为空");
        }
        if (!ID_PATTERN.matcher(value).matches()) {
            throw BusinessException.invalidParam(field + " 格式非法：需为 1-64 位字母、数字或 _ . : -");
        }
        return value;
    }

    public static String requireStatus(String value, String field) {
        if (value == null || value.isEmpty()) {
            throw BusinessException.invalidParam(field + " 不能为空");
        }
        if (!STATUS_PATTERN.matcher(value).matches()) {
            throw BusinessException.invalidParam(field + " 格式非法：需为大写字母开头的状态码");
        }
        return value;
    }

    public static LocalDateTime requireEventTime(String value) {
        if (value == null || value.isEmpty()) {
            throw BusinessException.invalidParam("eventTime 不能为空");
        }
        try {
            return TimeUtil.parseEventTime(value);
        } catch (RuntimeException ex) {
            throw BusinessException.invalidParam("eventTime 必须为带时区偏移的 ISO-8601 时间，例如 2026-12-27T10:15:30.250+08:00");
        }
    }

    public static String requireOrderType(String value) {
        if (value == null || value.isEmpty()) {
            throw BusinessException.invalidParam("orderType 不能为空");
        }
        if (!"BUY".equals(value) && !"SELL".equals(value)) {
            throw BusinessException.unsupportedValue("orderType 仅支持 BUY 或 SELL");
        }
        return value;
    }

    public static String requireDirection(String value) {
        if (value == null || value.isEmpty()) {
            throw BusinessException.invalidParam("direction 不能为空");
        }
        if (!"BUY".equals(value) && !"SELL".equals(value)) {
            throw BusinessException.unsupportedValue("direction 仅支持 BUY 或 SELL");
        }
        return value;
    }
}
