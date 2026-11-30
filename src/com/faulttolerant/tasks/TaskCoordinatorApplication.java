package com.faulttolerant.tasks;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class TaskCoordinatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(TaskCoordinatorApplication.class, args);
    }
}
