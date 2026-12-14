package com.druzod.fraud.engine.adapter.out.ai;

import com.druzod.fraud.engine.adapter.in.rest.ApiExceptionHandler;
import com.druzod.fraud.engine.application.engine.AnalystTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** AUD-03: a dead/slow provider call is bounded by the overall deadline. */
class SpringAiAnalystAssistantTimeoutTest {

    private SpringAiAnalystAssistant assistant(Duration timeout) {
        return new SpringAiAnalystAssistant(
                mock(ApplicationContext.class), null, JsonMapper.builder().build(), "OLLAMA", timeout);
    }

    @Test
    void slowCallTimesOutPromptly() throws Exception {
        var assistant = assistant(Duration.ofMillis(150));
        var latch = new CountDownLatch(1);
        long started = System.nanoTime();
        assertThatThrownBy(() -> assistant.callWithDeadline(() -> {
            latch.await(10, TimeUnit.SECONDS); // simulates a hung provider call
            return "never";
        })).isInstanceOf(AnalystTimeoutException.class)
                .hasMessageContaining("timed out");
        long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
        assertThat(elapsedMs).isLessThan(5_000);
        latch.countDown();
    }

    @Test
    void fastCallReturnsValueAndRuntimeFailuresPropagate() {
        var assistant = assistant(Duration.ofSeconds(5));
        assertThat(assistant.callWithDeadline(() -> "ok")).isEqualTo("ok");
        assertThatThrownBy(() -> assistant.callWithDeadline(() -> {
            throw new IllegalStateException("provider boom");
        })).isInstanceOf(IllegalStateException.class).hasMessageContaining("provider boom");
    }

    @Test
    void timeoutMapsTo503Not502() {
        var problem = new ApiExceptionHandler()
                .handleAnalystTimeout(new AnalystTimeoutException("analyst provider timed out after PT30S"));
        assertThat(problem.getStatus()).isEqualTo(503);
    }
}
