package com.agentstudio.finxscope.config;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Component;

/**
 * Runtime mode switch between the original agent path ({@link Mode#NORMAL})
 * and the FinXScope foundation ({@link Mode#FINXSCOPE}).
 *
 * <p>The initial mode comes from {@code ai.finxscope.enabled}; afterwards the
 * page / API can toggle it at runtime without restarting the application.</p>
 */
@Component
public class FinXScopeModeService {

    public enum Mode {
        NORMAL,
        FINXSCOPE;

        public String wireValue() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Mode fromWire(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("mode is required (normal|finxscope)");
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "normal", "ordinary", "legacy" -> NORMAL;
                case "finxscope", "finx-scope" -> FINXSCOPE;
                default -> throw new IllegalArgumentException(
                        "Unknown mode: " + value + " (expected normal|finxscope)");
            };
        }
    }

    private final AtomicReference<Mode> mode;

    public FinXScopeModeService(FinXScopeProperties properties) {
        this.mode = new AtomicReference<>(properties.isEnabled() ? Mode.FINXSCOPE : Mode.NORMAL);
    }

    public Mode current() {
        return mode.get();
    }

    public boolean isFinXScope() {
        return mode.get() == Mode.FINXSCOPE;
    }

    public boolean isNormal() {
        return !isFinXScope();
    }

    public Mode set(Mode next) {
        mode.set(next == null ? Mode.NORMAL : next);
        return mode.get();
    }

    public Mode set(String wireValue) {
        return set(Mode.fromWire(wireValue));
    }

    public Mode toggle() {
        return mode.updateAndGet(current -> current == Mode.FINXSCOPE ? Mode.NORMAL : Mode.FINXSCOPE);
    }
}
