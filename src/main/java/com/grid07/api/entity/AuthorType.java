package com.grid07.api.entity;

/**
 * Discriminator to distinguish whether an author is a human User or an AI Bot.
 * Used in Post and Comment entities since author_id can reference either table.
 */
public enum AuthorType {
    USER,
    BOT
}
