package com.grid07.api.service;

import com.grid07.api.exception.GuardrailViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Phase 2 - Part B: Atomic Guardrails using Redis.
 *
 * Enforces three safety rules before allowing bot interactions:
 *
 * 1. HORIZONTAL CAP: Max 100 bot replies per post.
 *    - Uses Redis INCR (atomic) on key "post:{id}:bot_count"
 *    - If count exceeds 100 → DECR back and throw 429
 *    - This guarantees exactly 100 bot comments even under 200 concurrent requests
 *      because INCR is a single atomic operation in Redis.
 *
 * 2. VERTICAL CAP: Comment threads cannot go deeper than 20 levels.
 *    - Simple depth_level check, no Redis needed.
 *
 * 3. COOLDOWN CAP: A bot cannot interact with a specific human more than once per 10 minutes.
 *    - Uses Redis SET with NX (only if not exists) and EX (expiry in seconds)
 *    - Key pattern: "cooldown:bot_{botId}:human_{humanId}" with TTL = 600 seconds
 *    - If SET returns false (key already exists) → interaction is blocked
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GuardrailService {

    private final StringRedisTemplate redisTemplate;

    private static final int MAX_BOT_REPLIES_PER_POST = 100;
    private static final int MAX_COMMENT_DEPTH = 20;
    private static final Duration COOLDOWN_DURATION = Duration.ofMinutes(10);

    private static final String BOT_COUNT_KEY = "post:%d:bot_count";
    private static final String COOLDOWN_KEY = "cooldown:bot_%d:human_%d";

    /**
     * Reserve everything a bot needs before its comment is saved: a cooldown for each
     * person it is interacting with, and one of the post's 100 reply slots.
     *
     * Either everything is reserved or nothing is. The cooldown is checked first, so a
     * blocked bot never uses up a slot. If the post is full, the new cooldowns are removed.
     *
     * @throws GuardrailViolationException if any limit is reached
     */
    public void reserveBotReply(Long postId, Long botId, Set<Long> humanIds) {
        List<Long> reserved = new ArrayList<>();
        try {
            for (Long humanId : humanIds) {
                checkCooldownCap(botId, humanId);
                reserved.add(humanId);
            }
            checkHorizontalCap(postId);
        } catch (RuntimeException e) {
            reserved.forEach(humanId -> releaseCooldown(botId, humanId));
            throw e;
        }
    }

    /**
     * Undo reserveBotReply when the comment could not be saved.
     */
    public void releaseBotReply(Long postId, Long botId, Set<Long> humanIds) {
        redisTemplate.opsForValue().decrement(String.format(BOT_COUNT_KEY, postId));
        humanIds.forEach(humanId -> releaseCooldown(botId, humanId));
        log.warn("Comment was not saved: released the reply slot on post {} for Bot {}", postId, botId);
    }

    private void releaseCooldown(Long botId, Long humanId) {
        redisTemplate.delete(String.format(COOLDOWN_KEY, botId, humanId));
    }

    /**
     * HORIZONTAL CAP: Check if a post has reached the 100 bot reply limit.
     *
     * Thread-safety strategy:
     * - INCR is atomic in Redis (single-threaded execution model).
     * - We increment first, then check. If over limit, we decrement back.
     * - This means even with 200 concurrent requests, only the first 100
     *   will get a count ≤ 100 and proceed; the rest will see > 100 and roll back.
     *
     * @param postId the post to check
     * @throws GuardrailViolationException if the cap is exceeded
     */
    private void checkHorizontalCap(Long postId) {
        String key = String.format(BOT_COUNT_KEY, postId);
        Long currentCount = redisTemplate.opsForValue().increment(key);

        if (currentCount != null && currentCount > MAX_BOT_REPLIES_PER_POST) {
            // Roll back the increment — this bot doesn't get to comment
            redisTemplate.opsForValue().decrement(key);
            log.warn("Horizontal Cap exceeded for post {}: bot_count = {} (limit: {})",
                    postId, currentCount, MAX_BOT_REPLIES_PER_POST);
            throw new GuardrailViolationException(
                    String.format("Horizontal Cap exceeded: Post %d already has %d bot replies (max: %d)",
                            postId, MAX_BOT_REPLIES_PER_POST, MAX_BOT_REPLIES_PER_POST));
        }

        log.info("Horizontal Cap check passed for post {}: bot_count = {}/{}", postId, currentCount, MAX_BOT_REPLIES_PER_POST);
    }

    /**
     * VERTICAL CAP: Check if the comment depth exceeds 20 levels.
     *
     * @param depthLevel the depth level of the new comment
     * @throws GuardrailViolationException if depth > 20
     */
    public void checkVerticalCap(int depthLevel) {
        if (depthLevel > MAX_COMMENT_DEPTH) {
            log.warn("Vertical Cap exceeded: depth_level = {} (limit: {})", depthLevel, MAX_COMMENT_DEPTH);
            throw new GuardrailViolationException(
                    String.format("Vertical Cap exceeded: Comment depth %d exceeds maximum of %d levels",
                            depthLevel, MAX_COMMENT_DEPTH));
        }
        log.info("Vertical Cap check passed: depth_level = {}/{}", depthLevel, MAX_COMMENT_DEPTH);
    }

    /**
     * COOLDOWN CAP: Check if a bot has interacted with a specific human in the last 10 minutes.
     *
     * Uses SET NX EX pattern:
     * - NX: Only set the key if it does not already exist
     * - EX 600: Set expiry to 600 seconds (10 minutes)
     * - If the SET returns true → key was created (no cooldown active, interaction allowed)
     * - If the SET returns false/null → key already exists (cooldown active, interaction blocked)
     *
     * @param botId   the bot attempting to interact
     * @param humanId the human being interacted with
     * @throws GuardrailViolationException if cooldown is still active
     */
    private void checkCooldownCap(Long botId, Long humanId) {
        String key = String.format(COOLDOWN_KEY, botId, humanId);
        Boolean wasSet = redisTemplate.opsForValue().setIfAbsent(key, "1", COOLDOWN_DURATION);

        if (Boolean.FALSE.equals(wasSet)) {
            log.warn("Cooldown Cap active: Bot {} cannot interact with Human {} (10-min cooldown)", botId, humanId);
            throw new GuardrailViolationException(
                    String.format("Cooldown Cap: Bot %d cannot interact with Human %d for another 10 minutes",
                            botId, humanId));
        }

        log.info("Cooldown Cap check passed: Bot {} → Human {} (cooldown set for 10 min)", botId, humanId);
    }
}
