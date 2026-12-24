package com.agentstudio.finxscope.observability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import org.springframework.stereotype.Component;

/**
 * Lightweight in-process business metrics registry (Prometheus-style names).
 * Can be bridged to Micrometer/Prometheus without changing instrumentation calls.
 */
@Component
public class MetricsRegistry {

    private final FinXScopeProperties properties;
    private final ConcurrentHashMap<String, LongAdder> counters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Timer> timers = new ConcurrentHashMap<>();

    public MetricsRegistry(FinXScopeProperties properties) {
        this.properties = properties;
    }

    public void increment(String name) {
        increment(name, 1);
    }

    public void increment(String name, long delta) {
        if (!properties.isMetricsEnabled()) {
            return;
        }
        counters.computeIfAbsent(name, key -> new LongAdder()).add(delta);
    }

    public void recordTime(String name, long millis) {
        if (!properties.isMetricsEnabled()) {
            return;
        }
        timers.computeIfAbsent(name, key -> new Timer()).record(Math.max(0, millis));
    }

    public long counter(String name) {
        LongAdder adder = counters.get(name);
        return adder == null ? 0 : adder.sum();
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Long> counterView = new TreeMap<>();
        counters.forEach((name, adder) -> counterView.put(name, adder.sum()));
        Map<String, Object> timerView = new TreeMap<>();
        timers.forEach((name, timer) -> timerView.put(name, timer.snapshot()));
        out.put("counters", counterView);
        out.put("timers", timerView);
        return out;
    }

    private static final class Timer {
        private long count;
        private long totalMillis;
        private long maxMillis;
        private long minMillis = Long.MAX_VALUE;

        synchronized void record(long millis) {
            count++;
            totalMillis += millis;
            maxMillis = Math.max(maxMillis, millis);
            minMillis = Math.min(minMillis, millis);
        }

        synchronized Map<String, Object> snapshot() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("count", count);
            out.put("totalMs", totalMillis);
            out.put("avgMs", count == 0 ? 0 : Math.round((double) totalMillis / count * 100.0) / 100.0);
            out.put("maxMs", maxMillis);
            out.put("minMs", count == 0 ? 0 : minMillis);
            return out;
        }
    }
}
