package dev.bojbot.demo;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 데모에서 일부러 낼 장애. /api/v1/demo/faults로 켜고 끈다. */
@Component
@Profile("demo")
public class DemoFaults {

    private volatile boolean solvedAcDown;
    private volatile double solvedAcErrorRate;
    private volatile long solvedAcDelayMs;
    private volatile boolean slackDown;

    public synchronized void apply(Settings s) {
        if (s.solvedAcDown() != null) {
            solvedAcDown = s.solvedAcDown();
        }
        if (s.solvedAcErrorRate() != null) {
            solvedAcErrorRate = Math.max(0, Math.min(1, s.solvedAcErrorRate()));
        }
        if (s.solvedAcDelayMs() != null) {
            solvedAcDelayMs = Math.max(0, s.solvedAcDelayMs());
        }
        if (s.slackDown() != null) {
            slackDown = s.slackDown();
        }
    }

    public Settings current() {
        return new Settings(solvedAcDown, solvedAcErrorRate, solvedAcDelayMs, slackDown);
    }

    public boolean solvedAcDown() {
        return solvedAcDown;
    }

    public double solvedAcErrorRate() {
        return solvedAcErrorRate;
    }

    public long solvedAcDelayMs() {
        return solvedAcDelayMs;
    }

    public boolean slackDown() {
        return slackDown;
    }

    public record Settings(Boolean solvedAcDown, Double solvedAcErrorRate, Long solvedAcDelayMs, Boolean slackDown) {
    }
}
