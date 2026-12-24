package com.agentstudio.finxscope.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinXScopeModeServiceTest {

    @Test
    void startsFromFinXScopeEnabledProperty() {
        FinXScopeProperties enabled = new FinXScopeProperties();
        assertThat(new FinXScopeModeService(enabled).current())
                .isEqualTo(FinXScopeModeService.Mode.FINXSCOPE);

        FinXScopeProperties disabled = new FinXScopeProperties();
        disabled.setEnabled(false);
        assertThat(new FinXScopeModeService(disabled).current())
                .isEqualTo(FinXScopeModeService.Mode.NORMAL);
    }

    @Test
    void switchesAndTogglesAtRuntime() {
        FinXScopeModeService service = new FinXScopeModeService(new FinXScopeProperties());
        assertThat(service.isFinXScope()).isTrue();

        assertThat(service.toggle()).isEqualTo(FinXScopeModeService.Mode.NORMAL);
        assertThat(service.isNormal()).isTrue();

        assertThat(service.set("finxscope")).isEqualTo(FinXScopeModeService.Mode.FINXSCOPE);
        assertThat(service.current().wireValue()).isEqualTo("finxscope");

        assertThat(service.set("normal")).isEqualTo(FinXScopeModeService.Mode.NORMAL);
    }

    @Test
    void rejectsUnknownMode() {
        FinXScopeModeService service = new FinXScopeModeService(new FinXScopeProperties());
        assertThatThrownBy(() -> service.set("turbo"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown mode");
    }
}
