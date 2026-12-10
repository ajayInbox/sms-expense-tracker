package com.finance.mvp;

import com.finance.mvp.auth.AdminSeedProperties;
import com.finance.mvp.auth.JwtProperties;
import com.finance.mvp.rules.AiProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties({JwtProperties.class, AdminSeedProperties.class, AiProperties.class})
public class FinanceMvpApplication {

    public static void main(String[] args) {
        SpringApplication.run(FinanceMvpApplication.class, args);
    }

    @Bean(name = "aiRuleExecutor")
    public Executor aiRuleExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("ai-rule-");
        executor.initialize();
        return executor;
    }
}
