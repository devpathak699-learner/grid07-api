package com.grid07.api.service;

import com.grid07.api.dto.CreateCommentRequest;
import com.grid07.api.entity.AuthorType;
import com.grid07.api.entity.Bot;
import com.grid07.api.entity.Comment;
import com.grid07.api.entity.Post;
import com.grid07.api.repository.BotRepository;
import com.grid07.api.repository.CommentRepository;
import com.grid07.api.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Core service for adding comments to posts.
 *
 * If the author is a BOT, all three guardrails are enforced BEFORE the database write:
 *   1. Vertical Cap (max 20 depth levels)
 *   2. Cooldown Cap (10 min per bot-human pair)
 *   3. Horizontal Cap (max 100 bot replies per post)
 *
 * This ensures data integrity: DB transactions are only committed
 * if the Redis guardrails allow the action.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CommentService {

    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final BotRepository botRepository;
    private final PostService postService;
    private final GuardrailService guardrailService;
    private final ViralityService viralityService;
    private final NotificationService notificationService;

    /**
     * Add a comment to a post.
     *
     * Flow:
     * 1. Validate post exists
     * 2. Validate author exists
     * 3. Calculate depth level from parent comment
     * 4. If BOT author → enforce all guardrails (Redis checks BEFORE DB write)
     * 5. Save comment to PostgreSQL
     * 6. Update virality score in Redis
     * 7. If BOT → trigger notification engine for the post owner
     */
    @Transactional
    public Comment addComment(Long postId, CreateCommentRequest request) {
        // 1. Validate post exists
        Post post = postService.findPostOrThrow(postId);

        // 2. Validate author exists
        validateAuthorExists(request.getAuthorId(), request.getAuthorType());

        // 3. Calculate depth level
        Comment parent = findParent(postId, request.getParentCommentId());
        int depthLevel = parent == null ? 0 : parent.getDepthLevel() + 1;

        // 4. If BOT → enforce guardrails BEFORE writing to DB
        if (request.getAuthorType() == AuthorType.BOT) {
            // Vertical Cap: depth must be ≤ 20
            guardrailService.checkVerticalCap(depthLevel);

            // Cooldown Cap (10 min per human) and Horizontal Cap (100 bot replies per post)
            Set<Long> humanIds = humansInvolved(post, parent);
            guardrailService.reserveBotReply(postId, request.getAuthorId(), humanIds);
            releaseIfNotSaved(postId, request.getAuthorId(), humanIds);
        }

        // 5. Save comment to PostgreSQL (only reaches here if guardrails pass)
        Comment comment = Comment.builder()
                .post(post)
                .authorId(request.getAuthorId())
                .authorType(request.getAuthorType())
                .content(request.getContent())
                .depthLevel(depthLevel)
                .parentCommentId(request.getParentCommentId())
                .build();

        Comment saved = commentRepository.save(comment);
        log.info("Comment created: id={}, postId={}, author={}({}), depth={}",
                saved.getId(), postId, saved.getAuthorType(), saved.getAuthorId(), saved.getDepthLevel());

        // 6. Update virality score
        if (request.getAuthorType() == AuthorType.BOT) {
            viralityService.addBotReplyPoints(postId);
        } else {
            viralityService.addHumanCommentPoints(postId);
        }

        // 7. If BOT interacting with a USER's post → trigger notification
        if (request.getAuthorType() == AuthorType.BOT && post.getAuthorType() == AuthorType.USER) {
            Bot bot = botRepository.findById(request.getAuthorId()).orElse(null);
            String botName = bot != null ? bot.getName() : "Bot " + request.getAuthorId();
            notificationService.handleBotInteraction(post.getAuthorId(), botName, postId);
        }

        return saved;
    }

    /**
     * Find the comment being replied to, or null for a top-level comment.
     * The parent must be on the same post, otherwise threads from different posts would mix.
     */
    private Comment findParent(Long postId, Long parentCommentId) {
        if (parentCommentId == null) {
            return null;
        }
        return commentRepository.findByIdAndPostId(parentCommentId, postId)
                .orElseThrow(() -> new EntityNotFoundException(
                        String.format("Parent comment %d not found on post %d", parentCommentId, postId)));
    }

    /**
     * The people a bot interacts with: the post's author and, for a reply, the author of
     * the comment being answered. Bots are left out, and the same person is counted once.
     */
    private Set<Long> humansInvolved(Post post, Comment parent) {
        Set<Long> humanIds = new LinkedHashSet<>();
        if (post.getAuthorType() == AuthorType.USER) {
            humanIds.add(post.getAuthorId());
        }
        if (parent != null && parent.getAuthorType() == AuthorType.USER) {
            humanIds.add(parent.getAuthorId());
        }
        return humanIds;
    }

    /**
     * Redis is not part of the database transaction, so if the transaction is rolled back
     * the slot and cooldowns have to be given back separately.
     */
    private void releaseIfNotSaved(Long postId, Long botId, Set<Long> humanIds) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    guardrailService.releaseBotReply(postId, botId, humanIds);
                }
            }
        });
    }

    private void validateAuthorExists(Long authorId, AuthorType authorType) {
        if (authorType == AuthorType.USER) {
            if (!userRepository.existsById(authorId)) {
                throw new EntityNotFoundException("User not found with id: " + authorId);
            }
        } else if (authorType == AuthorType.BOT) {
            if (!botRepository.existsById(authorId)) {
                throw new EntityNotFoundException("Bot not found with id: " + authorId);
            }
        }
    }
}
