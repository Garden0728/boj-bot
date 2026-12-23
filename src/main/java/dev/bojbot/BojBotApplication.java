package dev.bojbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class BojBotApplication {

    public static void main(String[] args) {
        SpringApplication.run(BojBotApplication.class, args);
    }

}
