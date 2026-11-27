package com.joao.vitrify;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VitrifyApplication {

    public static void main(String[] args) {
        SpringApplication.run(VitrifyApplication.class, args);
    }
}
