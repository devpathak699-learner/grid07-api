package com.grid07.api.exception;

/**
 * Thrown when a bot interaction is blocked by one of the Redis guardrails:
 * - Horizontal Cap (100 bot replies per post)
 * - Vertical Cap (20 depth levels)
 * - Cooldown Cap (10 min per bot-human pair)
 */
public class GuardrailViolationException extends RuntimeException {

    public GuardrailViolationException(String message) {
        super(message);
    }
}
