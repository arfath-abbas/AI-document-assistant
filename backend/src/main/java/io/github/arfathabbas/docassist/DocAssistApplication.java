package io.github.arfathabbas.docassist;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class DocAssistApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocAssistApplication.class, args);
    }
}
