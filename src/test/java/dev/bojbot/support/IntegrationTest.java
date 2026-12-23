package dev.bojbot.support;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.github.tomakehurst.wiremock.WireMockServer;
import dev.bojbot.TestcontainersConfiguration;
import dev.bojbot.notification.Notifier;
import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 진짜 MariaDB, Redis(Testcontainers) + 가짜 solved.ac(WireMock) + 가짜 Notifier + 움직이는 시계. 스케줄러는 꺼 둔다. */
@SpringBootTest(properties = {"scheduling.enabled=false", "slack.bot-token=", "slack.channel-id=", "collector.mode=fixed",
        "solvedac.oauth.redirect-uri=http://localhost/oauth/solvedac/callback",
        "solvedac.oauth.token-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@Import({TestcontainersConfiguration.class, IntegrationTest.Fakes.class})
public abstract class IntegrationTest {

    public static final Instant START = Instant.parse("2026-12-22T01:00:00Z");

    /**
     * 가짜 solved.ac. 테스트 클래스마다 새로 띄우면 포트가 바뀌는데, 스프링 컨텍스트는 클래스끼리 재사용돼서
     * 두 번째 클래스부터 옛 포트를 부른다. 그래서 JVM에 하나만 띄워 두고 계속 쓴다.
     */
    protected static final WireMockServer solvedAc = new WireMockServer(wireMockConfig().dynamicPort());

    static {
        solvedAc.start();
    }

    @DynamicPropertySource
    static void solvedAcProperties(DynamicPropertyRegistry registry) {
        registry.add("solvedac.base-url", solvedAc::baseUrl);
        registry.add("solvedac.client-id", () -> "test-client");
        registry.add("solvedac.client-secret", () -> "test-secret");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        FakeNotifier fakeNotifier() {
            return new FakeNotifier();
        }

        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(START);
        }
    }
}
