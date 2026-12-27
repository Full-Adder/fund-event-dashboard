package com.fund.dashboard.dashboard.dto;

public record HoldingView(String productCode, String shares, String nav, String navTime, boolean navAvailable,
                          String holdingAmount) {
}
