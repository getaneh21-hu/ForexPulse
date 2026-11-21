
package com.getaneh.forexpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ForexpulseApplication {

    public static void main(String[] args) {
        SpringApplication.run(ForexpulseApplication.class, args);
    }
}
