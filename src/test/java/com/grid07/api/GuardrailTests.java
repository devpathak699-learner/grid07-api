package com.grid07.api;

import com.grid07.api.entity.Comment;
import com.grid07.api.exception.GuardrailViolationException;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.grid07.api.entity.AuthorType.BOT;
import static com.grid07.api.entity.AuthorType.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GuardrailTests extends IntegrationTestBase {

    @Test
    void exactly100Of200SimultaneousBotRepliesAreSaved() throws Exception {
        Long postId = postBy(USER, newUser());
        List<Callable<Boolean>> replies = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            Long botId = newBot();
            replies.add(() -> {
                try {
                    comment(postId, BOT, botId, null);
                    return true;
                } catch (GuardrailViolationException e) {
                    return false;
                }
            });
        }

        ExecutorService pool = Executors.newFixedThreadPool(50);
        int accepted = 0;
        try {
            for (Future<Boolean> result : pool.invokeAll(replies)) {
                if (result.get()) {
                    accepted++;
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(accepted).isEqualTo(100);
        assertThat(comments.count()).isEqualTo(100);
        assertThat(botCount(postId)).isEqualTo("100");
    }

    @Test
    void botBlockedByCooldownDoesNotUseUpAReplySlot() {
        Long postId = postBy(USER, newUser());
        Long botId = newBot();
        comment(postId, BOT, botId, null);

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> comment(postId, BOT, botId, null))
                    .isInstanceOf(GuardrailViolationException.class)
                    .hasMessageContaining("Cooldown");
        }

        assertThat(botCount(postId)).isEqualTo("1");
    }

    @Test
    void botRejectedByFullPostDoesNotStartACooldown() {
        Long userId = newUser();
        Long fullPost = postBy(USER, userId);
        Long otherPost = postBy(USER, userId);
        Long botId = newBot();
        redis.opsForValue().set("post:" + fullPost + ":bot_count", "100");

        assertThatThrownBy(() -> comment(fullPost, BOT, botId, null)).hasMessageContaining("Horizontal Cap");

        assertThat(comment(otherPost, BOT, botId, null).getId()).isNotNull();
    }

    @Test
    void failedSaveReleasesTheReplySlotAndCooldown() {
        Long postId = postBy(USER, newUser());
        Long botId = newBot();

        // The database does not allow empty content, so this save fails after the Redis checks pass
        assertThatThrownBy(() -> comment(postId, BOT, botId, null, null)).isInstanceOf(RuntimeException.class);

        assertThat(botCount(postId)).isEqualTo("0");
        assertThat(comment(postId, BOT, botId, null).getId()).isNotNull();
    }

    @Test
    void cooldownAppliesToThePersonWhoseCommentIsAnswered() {
        Long userId = newUser();
        Long botId = newBot();
        Long postId = postBy(BOT, newBot());
        Long first = comment(postId, USER, userId, null).getId();
        Long second = comment(postId, USER, userId, null).getId();
        comment(postId, BOT, botId, first);

        assertThatThrownBy(() -> comment(postId, BOT, botId, second))
                .isInstanceOf(GuardrailViolationException.class)
                .hasMessageContaining("Cooldown");

        Long otherPersonsComment = comment(postId, USER, newUser(), null).getId();
        assertThat(comment(postId, BOT, botId, otherPersonsComment).getId()).isNotNull();
    }

    @Test
    void replyMustBelongToTheSamePost() {
        Long userId = newUser();
        Long postA = postBy(USER, userId);
        Long postB = postBy(USER, userId);
        Long commentOnA = comment(postA, USER, userId, null).getId();

        assertThatThrownBy(() -> comment(postB, USER, userId, commentOnA))
                .isInstanceOf(EntityNotFoundException.class);

        assertThat(comment(postA, USER, userId, commentOnA).getDepthLevel()).isEqualTo(1);
    }

    @Test
    void botCannotReplyDeeperThan20Levels() {
        Long userId = newUser();
        Long postId = postBy(BOT, newBot());
        Comment last = comment(postId, USER, userId, null);
        while (last.getDepthLevel() < 19) {
            last = comment(postId, USER, userId, last.getId());
        }
        Comment level20 = comment(postId, BOT, newBot(), last.getId());
        assertThat(level20.getDepthLevel()).isEqualTo(20);

        assertThatThrownBy(() -> comment(postId, BOT, newBot(), level20.getId()))
                .isInstanceOf(GuardrailViolationException.class)
                .hasMessageContaining("Vertical Cap");
    }
}
