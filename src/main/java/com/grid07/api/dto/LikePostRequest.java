package com.grid07.api.dto;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LikePostRequest {

    @NotNull(message = "User ID is required")
    private Long userId;
}
