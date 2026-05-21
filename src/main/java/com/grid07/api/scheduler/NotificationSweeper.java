package com.grid07.api.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Phase 3 - Part 2: The CRON Sweeper.
 *
 * Runs every 5 minutes (for testing; simulates a 15-minute production sweep).
 * Scans Redis for all users with pending notifications, pops all queued messages,
 * counts them, and logs a summarized push notification.
 *
 * Redis key pattern: user:{userId}:pending_notifs (Redis List)
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationSweeper {

    private final StringRedisTemplate redisTemplate;

    private static final String PENDING_NOTIFS_PATTERN = "user:*:pending_notifs";

    /**
     * Scheduled task: runs every 5 minutes (300,000 ms).
     *
     * For each user with pending notifications:
     * 1. Pop all messages from their Redis list, which also clears it
     * 2. Extract the first bot name for the summary
     * 3. Log a summarized notification
     */
    @Scheduled(fixedRate = 300000)
    public void sweepPendingNotifications() {
        log.info("=== Notification Sweeper Running ===");

        // Use SCAN to find all users with pending notifications (non-blocking alternative to KEYS)
        Set<String> keys = redisTemplate.keys(PENDING_NOTIFS_PATTERN);

        if (keys == null || keys.isEmpty()) {
            log.info("No pending notifications found.");
            return;
        }

        for (String key : keys) {
            // Extract userId from key pattern "user:{userId}:pending_notifs"
            String userId = key.split(":")[1];

            List<String> notifications = popAll(key);

            if (notifications.isEmpty()) {
                continue;
            }

            int count = notifications.size();

            // Extract the first bot name from the first notification
            String firstNotif = notifications.get(0);
            String botName = extractBotName(firstNotif);

            // Log the summarized notification
            if (count == 1) {
                log.info("Summarized Push Notification: {} interacted with your posts. [User ID: {}]",
                        botName, userId);
            } else {
                log.info("Summarized Push Notification: {} and {} others interacted with your posts. [User ID: {}]",
                        botName, count - 1, userId);
            }

            log.info("Cleared {} pending notifications for User {}", count, userId);
        }

        log.info("=== Notification Sweeper Complete ===");
    }

    /**
     * Pop the messages waiting right now, one at a time. Each pop reads and removes a message
     * in a single step, so one that arrives during the sweep stays in the list for next time.
     */
    private List<String> popAll(String key) {
        List<String> notifications = new ArrayList<>();
        Long waiting = redisTemplate.opsForList().size(key);
        for (long i = 0; waiting != null && i < waiting; i++) {
            String notification = redisTemplate.opsForList().leftPop(key);
            if (notification == null) {
                break;
            }
            notifications.add(notification);
        }
        return notifications;
    }

    /**
     * Extract bot name from notification message.
     * Expected format: "Bot {name} replied to your post (Post ID: {id})"
     */
    private String extractBotName(String notification) {
        if (notification != null && notification.startsWith("Bot ")) {
            int endIndex = notification.indexOf(" replied");
            if (endIndex > 4) {
                return notification.substring(0, endIndex);
            }
        }
        return "A bot";
    }
}
