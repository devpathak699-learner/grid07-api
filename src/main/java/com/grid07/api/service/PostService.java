package com.grid07.api.service;

import com.grid07.api.dto.CreatePostRequest;
import com.grid07.api.entity.AuthorType;
import com.grid07.api.entity.Post;
import com.grid07.api.repository.BotRepository;
import com.grid07.api.repository.PostRepository;
import com.grid07.api.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostService {

    private final PostRepository postRepository;
    private final UserRepository userRepository;
    private final BotRepository botRepository;

    /**
     * Create a new post.
     * Validates that the author exists in the corresponding table (User or Bot).
     */
    @Transactional
    public Post createPost(CreatePostRequest request) {
        // Validate author exists
        validateAuthorExists(request.getAuthorId(), request.getAuthorType());

        Post post = Post.builder()
                .authorId(request.getAuthorId())
                .authorType(request.getAuthorType())
                .content(request.getContent())
                .build();

        Post saved = postRepository.save(post);
        log.info("Post created: id={}, author={}({}), content length={}",
                saved.getId(), saved.getAuthorType(), saved.getAuthorId(), saved.getContent().length());
        return saved;
    }

    /**
     * Find a post by ID or throw 404.
     */
    public Post findPostOrThrow(Long postId) {
        return postRepository.findById(postId)
                .orElseThrow(() -> new EntityNotFoundException("Post not found with id: " + postId));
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
