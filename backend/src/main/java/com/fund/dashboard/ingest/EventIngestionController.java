package com.fund.dashboard.ingest;

import com.fund.dashboard.common.ApiResponse;
import com.fund.dashboard.common.event.NavEventRequest;
import com.fund.dashboard.common.event.OrderStatusEventRequest;
import com.fund.dashboard.common.event.ShareChangeEventRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/events")
@Profile({"local", "ingest"})
public class EventIngestionController {

    private final EventIngestService eventIngestService;

    public EventIngestionController(EventIngestService eventIngestService) {
        this.eventIngestService = eventIngestService;
    }

    @PostMapping("/order-status")
    public ApiResponse<EventIngestService.IngestReceipt> orderStatus(@RequestBody OrderStatusEventRequest request) {
        return ApiResponse.ok("accepted", eventIngestService.ingestOrderStatus(request));
    }

    @PostMapping("/share-change")
    public ApiResponse<EventIngestService.IngestReceipt> shareChange(@RequestBody ShareChangeEventRequest request) {
        return ApiResponse.ok("accepted", eventIngestService.ingestShareChange(request));
    }

    @PostMapping("/nav")
    public ApiResponse<EventIngestService.IngestReceipt> nav(@RequestBody NavEventRequest request) {
        return ApiResponse.ok("accepted", eventIngestService.ingestNav(request));
    }
}
