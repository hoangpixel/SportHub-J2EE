package com.sporthub.dto.request;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
public record UpdateReviewRequest(
                                  @JsonDeserialize(using = CreateReviewRequest.IntegerRatingDeserializer.class)
                                  @NotNull @Min(1) @Max(5) Integer rating,
                                  @Size(max=2000) String comment,
                                  LocalDateTime expectedUpdatedAt) {}
