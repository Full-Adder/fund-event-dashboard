package com.fund.dashboard.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

public final class Decimals {

    private static final Pattern POSITIVE_2 = Pattern.compile("^\\d{1,18}(\\.\\d{1,2})?$");
    private static final Pattern POSITIVE_4 = Pattern.compile("^\\d{1,16}(\\.\\d{1,4})?$");

    private Decimals() {
    }

    public static BigDecimal parsePositive(String raw, String field, int scale) {
        if (raw == null || raw.isEmpty()) {
            throw BusinessException.invalidParam(field + " 不能为空");
        }
        Pattern pattern = scale == 2 ? POSITIVE_2 : POSITIVE_4;
        if (!pattern.matcher(raw).matches()) {
            throw BusinessException.invalidParam(field + " 必须为最多 " + scale + " 位小数的正数（十进制字符串）");
        }
        BigDecimal value = new BigDecimal(raw);
        if (value.signum() <= 0) {
            throw BusinessException.invalidParam(field + " 必须大于 0");
        }
        return value.setScale(scale, RoundingMode.UNNECESSARY);
    }
}
