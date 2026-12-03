package me.maiz.prepare.agentscopedemo.config;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

public class SseDataFilter extends Filter<ILoggingEvent> {

    @Override
    public FilterReply decide(ILoggingEvent event) {
        String msg = event.getFormattedMessage();
        if (msg != null && msg.startsWith("SSE data:")) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }
}