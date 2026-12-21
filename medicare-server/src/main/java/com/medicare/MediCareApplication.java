package com.medicare;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 应用入口。
 * <p>
 * 开启定时任务（当前只有幂等键过期清理，每日 03:30）：集中在此处声明，
 * 避免在业务类上散落 {@code @EnableScheduling}；测试可通过
 * {@code medicare.idempotency.cleanup-enabled=false} 关闭清理任务。
 */
@EnableScheduling
@SpringBootApplication
public class MediCareApplication {

    public static void main(String[] args) {
        SpringApplication.run(MediCareApplication.class, args);
    }
}