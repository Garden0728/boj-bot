package dev.bojbot.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("demo")
public record DemoProperties(int users, double solvesPerUserPerHour) {

    public DemoProperties {
        if (users <= 0) {
            users = 50;
        }
        if (solvesPerUserPerHour <= 0) {
            solvesPerUserPerHour = 12;
        }
    }
}
