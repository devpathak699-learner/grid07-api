package com.grid07.api;

import com.grid07.api.scheduler.NotificationSweeper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.grid07.api.entity.AuthorType.BOT;
import static com.grid07.api.entity.AuthorType.USER;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class NotificationTests extends IntegrationTestBase {

    @Autowired private NotificationSweeper sweeper;

    @Test
    void firstReplyNotifiesAtOnceAndLaterOnesAreSummarised(CapturedOutput output) {
        Long userId = newUser();
        Long postId = postBy(USER, userId);
        for (int i = 0; i < 4; i++) {
            comment(postId, BOT, newBot(), null);
        }
        assertThat(output).containsOnlyOnce("Push Notification Sent to User " + userId);

        sweeper.sweepPendingNotifications();

        assertThat(output).contains("Bot TestBot and 2 others interacted with your posts. [User ID: " + userId + "]");
        assertThat(redis.hasKey("user:" + userId + ":pending_notifs")).isFalse();
    }

    @Test
    void notificationsArrivingDuringASweepAreNotLost(CapturedOutput output) {
        int sent = 3000;
        CompletableFuture<Void> sender = CompletableFuture.runAsync(() -> {
            for (int i = 0; i < sent; i++) {
                redis.opsForList().rightPush("user:777:pending_notifs", "Bot TestBot replied to your post (Post ID: 1)");
            }
        });
        while (!sender.isDone()) {
            sweeper.sweepPendingNotifications();
        }
        sender.join();
        sweeper.sweepPendingNotifications();

        int reported = 0;
        Matcher matcher = Pattern.compile("Cleared (\\d+) pending notifications for User 777").matcher(output.getOut());
        while (matcher.find()) {
            reported += Integer.parseInt(matcher.group(1));
        }
        assertThat(reported).isEqualTo(sent);
    }
}
