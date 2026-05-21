package com.grid07.api.dto;

import com.grid07.api.entity.AuthorType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateCommentRequest {

    @NotNull(message = "Author ID is required")
    private Long authorId;

    @NotNull(message = "Author type is required (USER or BOT)")
    private AuthorType authorType;

    @NotBlank(message = "Content cannot be empty")
    private String content;

    /**
     * Optional: ID of the parent comment for nested replies.
     * If null, this is a top-level comment on the post.
     */
    private Long parentCommentId;
}
