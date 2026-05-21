package com.grid07.api.service;

import com.grid07.api.dto.LikePostRequest;
import com.grid07.api.entity.Post;
import com.grid07.api.entity.PostLike;
import com.grid07.api.repository.PostLikeRepository;
import com.grid07.api.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class LikeService {

    private final PostLikeRepository postLikeRepository;
    private final UserRepository userRepository;
    private final PostService postService;
    private final ViralityService viralityService;

    /**
     * Like a post.
     * - Validates user and post exist
     * - Prevents duplicate likes
     * - Updates virality score (+20 for human like)
     */
    @Transactional
    public PostLike likePost(Long postId, LikePostRequest request) {
        // Validate post exists
        Post post = postService.findPostOrThrow(postId);

        // Validate user exists
        if (!userRepository.existsById(request.getUserId())) {
            throw new EntityNotFoundException("User not found with id: " + request.getUserId());
        }

        // Check for duplicate like
        if (postLikeRepository.existsByPostIdAndUserId(postId, request.getUserId())) {
            throw new IllegalStateException(
                    String.format("User %d has already liked Post %d", request.getUserId(), postId));
        }

        // Save like
        PostLike like = PostLike.builder()
                .post(post)
                .userId(request.getUserId())
                .build();

        PostLike saved = postLikeRepository.save(like);
        log.info("Post liked: postId={}, userId={}", postId, request.getUserId());

        // Update virality score: +20 for human like
        viralityService.addHumanLikePoints(postId);

        return saved;
    }
}
