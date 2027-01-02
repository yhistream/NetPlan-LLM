package com.guet.netplanllm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class NetPlanLlmApplication {

    public static void main(String[] args) {
        SpringApplication.run(NetPlanLlmApplication.class, args);
    }

}