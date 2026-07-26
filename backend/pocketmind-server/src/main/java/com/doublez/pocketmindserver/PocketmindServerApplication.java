package com.doublez.pocketmindserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication(scanBasePackages = {"com.doublez.pocketmindserver", "com.doublez.pocketmind.common"})
@ConfigurationPropertiesScan(basePackages = {"com.doublez.pocketmindserver", "com.doublez.pocketmind.common"})
public class PocketmindServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(PocketmindServerApplication.class, args);
    }

}
