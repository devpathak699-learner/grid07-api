package com.grid07.api.controller;

import com.grid07.api.dto.CreateCommentRequest;
import com.grid07.api.dto.CreatePostRequest;
import com.grid07.api.dto.LikePostRequest;
import com.grid07.api.entity.Comment;
import com.grid07.api.entity.Post;
import com.grid07.api.entity.PostLike;
import com.grid07.api.service.CommentService;
import com.grid07.api.service.LikeService;
import com.grid07.api.service.PostService;
import com.grid07.api.service.ViralityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;
    private final CommentService commentService;
    private final LikeService likeService;
    private final ViralityService viralityService;

    /**
     * POST /api/posts - Create a new post.
     */
    @PostMapping("/posts")
    public ResponseEntity<Map<String, Object>> createPost(@Valid @RequestBody CreatePostRequest request) {
        Post post = postService.createPost(request);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Post created successfully");
        response.put("postId", post.getId());
        response.put("authorId", post.getAuthorId());
        response.put("authorType", post.getAuthorType());
        response.put("content", post.getContent());
        response.put("createdAt", post.getCreatedAt().toString());

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * POST /api/posts/{postId}/comments - Add a comment to a post.
     */
    @PostMapping("/posts/{postId}/comments")
    public ResponseEntity<Map<String, Object>> addComment(
            @PathVariable Long postId,
            @Valid @RequestBody CreateCommentRequest request) {

        Comment comment = commentService.addComment(postId, request);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Comment added successfully");
        response.put("commentId", comment.getId());
        response.put("postId", postId);
        response.put("authorId", comment.getAuthorId());
        response.put("authorType", comment.getAuthorType());
        response.put("content", comment.getContent());
        response.put("depthLevel", comment.getDepthLevel());
        response.put("parentCommentId", comment.getParentCommentId());
        response.put("createdAt", comment.getCreatedAt().toString());

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * POST /api/posts/{postId}/like - Like a post.
     */
    @PostMapping("/posts/{postId}/like")
    public ResponseEntity<Map<String, Object>> likePost(
            @PathVariable Long postId,
            @Valid @RequestBody LikePostRequest request) {

        PostLike like = likeService.likePost(postId, request);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Post liked successfully");
        response.put("postId", postId);
        response.put("userId", like.getUserId());
        response.put("viralityScore", viralityService.getViralityScore(postId));
        response.put("createdAt", like.getCreatedAt().toString());

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
