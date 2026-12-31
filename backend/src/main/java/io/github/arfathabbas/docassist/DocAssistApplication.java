package io.github.arfathabbas.docassist;

import org.springframework.boot.SpringApplication;
import java.time.Clock;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@ConfigurationPropertiesScan
public class DocAssistApplication {

    /** The time, in UTC; daily limits start at midnight UTC. Tests can replace it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }


    public static void main(String[] args) {
        SpringApplication.run(DocAssistApplication.class, args);
    }
}
