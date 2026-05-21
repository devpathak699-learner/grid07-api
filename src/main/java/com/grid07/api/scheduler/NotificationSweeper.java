package com.grid07.api.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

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
     * 1. Pop all messages from their Redis list
     * 2. Extract the first bot name for the summary
     * 3. Log a summarized notification
     * 4. Clear the Redis list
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

            // Get all pending notifications
            List<String> notifications = redisTemplate.opsForList().range(key, 0, -1);

            if (notifications == null || notifications.isEmpty()) {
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

            // Clear the Redis list for this user
            redisTemplate.delete(key);
            log.info("Cleared {} pending notifications for User {}", count, userId);
        }

        log.info("=== Notification Sweeper Complete ===");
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
