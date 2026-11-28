package com.finance.mvp;

import com.finance.mvp.auth.AdminSeedProperties;
import com.finance.mvp.auth.JwtProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({JwtProperties.class, AdminSeedProperties.class})
public class FinanceMvpApplication {

    public static void main(String[] args) {
        SpringApplication.run(FinanceMvpApplication.class, args);
    }
}
