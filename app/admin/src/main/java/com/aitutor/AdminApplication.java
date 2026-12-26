package com.aitutor;

import com.aitutor.app.admin.account.AdminAccountCommands;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AdminApplication {
    public static void main(String[] args) {
        if (!AdminAccountCommands.runIfRequested(args)) {
            SpringApplication.run(AdminApplication.class, args);
        }
    }
}
