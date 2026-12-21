package com.medicare.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时预热 AI 工作提醒，避免用户打开助手时现场等待模型。
 */
@Component
@RequiredArgsConstructor
public class AiReminderSchedulerService {

    private final AiReminderService aiReminderService;

    @Value("${ai.reminders.enabled:true}")
    private boolean enabled;

    @Scheduled(fixedDelayString = "${ai.reminders.refresh-ms:600000}",
            initialDelayString = "${ai.reminders.initial-delay-ms:60000}")
    public void refresh() {
        if (enabled) {
            aiReminderService.refreshAll();
        }
    }
}
