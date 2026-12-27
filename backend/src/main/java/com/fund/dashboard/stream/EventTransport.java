package com.fund.dashboard.stream;

import com.fund.dashboard.common.event.EventMessage;

public interface EventTransport {
    /** 将已进入 Outbox 的事件投递给处理链路（local：进程内调度；kafka：按业务 key 投递 topic）。 */
    void publish(EventMessage message);
}
