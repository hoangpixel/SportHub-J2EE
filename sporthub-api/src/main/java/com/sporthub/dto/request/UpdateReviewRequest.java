package com.sporthub.dto.request;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
public record UpdateReviewRequest(@NotNull @Min(1) @Max(5) Integer rating,
                                  @Size(max=2000) String comment,
                                  LocalDateTime expectedUpdatedAt) {}
