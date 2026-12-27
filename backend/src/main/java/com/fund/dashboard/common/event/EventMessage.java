package com.fund.dashboard.common.event;

public record EventMessage(String eventId, String eventType, String partitionKey) {
}
