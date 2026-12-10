package com.sporthub.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.sporthub.enums.SportStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SportRequest {

    @NotBlank(message = "Tên môn thể thao không được để trống")
    @Size(max = 100)
    private String name;

    @Size(max = 500)
    private String description;

    @Size(max = 500)
    private String iconUrl;

    @NotNull(message = "Thời lượng trận mặc định không được để trống")
    @Min(value = 1, message = "Thời lượng trận phải lớn hơn 0 phút")
    private Integer defaultMatchDurationMinutes;

    private SportStatus status;

    @JsonSetter("status")
    public void setStatus(String status) {
        if (status == null) throw new IllegalArgumentException("Status must be ACTIVE or INACTIVE");
        this.status = SportStatus.valueOf(status);
    }
}
