package com.grid07.api.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Phase 3 - Part 1: The Notification Engine (Smart Batching).
 *
 * Prevents notification spam from bot interactions by throttling notifications:
 * - If a user has NOT received a notification in the last 15 minutes → send immediately.
 * - If a user HAS received a notification in the last 15 minutes → queue it in Redis for batching.
 *
 * Redis keys:
 *   - notif_cooldown:user:{userId}   → TTL 15 min, indicates a notification was recently sent
 *   - user:{userId}:pending_notifs   → Redis List storing queued notification messages
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private final StringRedisTemplate redisTemplate;

    private static final Duration NOTIFICATION_COOLDOWN = Duration.ofMinutes(15);
    private static final String COOLDOWN_KEY = "notif_cooldown:user:%d";
    private static final String PENDING_NOTIFS_KEY = "user:%d:pending_notifs";

    /**
     * Handle a bot interaction notification for a user.
     *
     * @param userId  the user who owns the post
     * @param botName the name of the bot that interacted
     * @param postId  the post that was interacted with
     */
    public void handleBotInteraction(Long userId, String botName, Long postId) {
        String cooldownKey = String.format(COOLDOWN_KEY, userId);
        String pendingKey = String.format(PENDING_NOTIFS_KEY, userId);
        String notifMessage = String.format("Bot %s replied to your post (Post ID: %d)", botName, postId);

        // Check if user has received a notification in the last 15 minutes
        Boolean cooldownExists = redisTemplate.hasKey(cooldownKey);

        if (Boolean.TRUE.equals(cooldownExists)) {
            // YES: User was recently notified → queue the notification for batching
            redisTemplate.opsForList().rightPush(pendingKey, notifMessage);
            log.info("Notification queued for User {}: {}", userId, notifMessage);
        } else {
            // NO: User has NOT been recently notified → send immediately and set cooldown
            log.info("Push Notification Sent to User {}: {}", userId, notifMessage);

            // Set the 15-minute cooldown key
            redisTemplate.opsForValue().set(cooldownKey, "1", NOTIFICATION_COOLDOWN);
        }
    }
}
