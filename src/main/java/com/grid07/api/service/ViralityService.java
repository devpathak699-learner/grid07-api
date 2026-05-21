package com.grid07.api.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Phase 2 - Part A: The Virality Score Engine.
 *
 * Tracks post engagement in real-time using Redis counters.
 * Each interaction type adds a different number of points:
 *   - Bot Reply   = +1 point
 *   - Human Like  = +20 points
 *   - Human Comment = +50 points
 *
 * Redis key pattern: post:{postId}:virality_score
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ViralityService {

    private final StringRedisTemplate redisTemplate;

    private static final String VIRALITY_KEY_PREFIX = "post:%d:virality_score";

    /**
     * +1 point for a bot replying to a post.
     */
    public void addBotReplyPoints(Long postId) {
        String key = String.format(VIRALITY_KEY_PREFIX, postId);
        Long newScore = redisTemplate.opsForValue().increment(key, 1);
        log.info("Virality Score updated for post {}: +1 (Bot Reply) → total = {}", postId, newScore);
    }

    /**
     * +20 points for a human liking a post.
     */
    public void addHumanLikePoints(Long postId) {
        String key = String.format(VIRALITY_KEY_PREFIX, postId);
        Long newScore = redisTemplate.opsForValue().increment(key, 20);
        log.info("Virality Score updated for post {}: +20 (Human Like) → total = {}", postId, newScore);
    }

    /**
     * +50 points for a human commenting on a post.
     */
    public void addHumanCommentPoints(Long postId) {
        String key = String.format(VIRALITY_KEY_PREFIX, postId);
        Long newScore = redisTemplate.opsForValue().increment(key, 50);
        log.info("Virality Score updated for post {}: +50 (Human Comment) → total = {}", postId, newScore);
    }

    /**
     * Get the current virality score for a post.
     */
    public long getViralityScore(Long postId) {
        String key = String.format(VIRALITY_KEY_PREFIX, postId);
        String value = redisTemplate.opsForValue().get(key);
        return value != null ? Long.parseLong(value) : 0L;
    }
}
