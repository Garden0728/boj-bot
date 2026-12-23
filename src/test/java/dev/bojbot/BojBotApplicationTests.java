package dev.bojbot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = {"slack.bot-token=", "slack.channel-id="})
@Import(TestcontainersConfiguration.class)
class BojBotApplicationTests {

    @Test
    void contextLoads() {
    }
}
