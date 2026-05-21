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

/**
 * Core service for adding comments to posts.
 *
 * If the author is a BOT, all three guardrails are enforced BEFORE the database write:
 *   1. Horizontal Cap (max 100 bot replies per post)
 *   2. Vertical Cap (max 20 depth levels)
 *   3. Cooldown Cap (10 min per bot-human pair)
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
        int depthLevel = calculateDepthLevel(request.getParentCommentId());

        // 4. If BOT → enforce guardrails BEFORE writing to DB
        if (request.getAuthorType() == AuthorType.BOT) {
            // Vertical Cap: depth must be ≤ 20
            guardrailService.checkVerticalCap(depthLevel);

            // Horizontal Cap: max 100 bot replies per post (atomic INCR in Redis)
            guardrailService.checkHorizontalCap(postId);

            // Cooldown Cap: bot can't interact with same human within 10 min
            // Only applies if the post author is a human
            if (post.getAuthorType() == AuthorType.USER) {
                guardrailService.checkCooldownCap(request.getAuthorId(), post.getAuthorId());
            }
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
     * Calculate the depth level for a new comment.
     * - Top-level comment (no parent) → depth = 0
     * - Reply to a comment → parent's depth + 1
     */
    private int calculateDepthLevel(Long parentCommentId) {
        if (parentCommentId == null) {
            return 0; // Top-level comment
        }
        Comment parent = commentRepository.findById(parentCommentId)
                .orElseThrow(() -> new EntityNotFoundException("Parent comment not found with id: " + parentCommentId));
        return parent.getDepthLevel() + 1;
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
