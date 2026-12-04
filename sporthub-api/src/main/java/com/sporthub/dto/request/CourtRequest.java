package com.sporthub.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CourtRequest {

    @jakarta.validation.constraints.Pattern(
            regexp = "AVAILABLE|MAINTENANCE|INACTIVE",
            message = "Trạng thái sân không hợp lệ")
    private String status;

    @NotNull(message = "venueId không được để trống")
    @Schema(example = "1")
    private Long venueId;

    @NotNull(message = "sportId không được để trống")
    @Schema(example = "1")
    private Long sportId;

    @NotBlank(message = "Tên sân không được để trống")
    @Size(max = 150)
    @Schema(example = "Sân Cầu Lông Số 1")
    private String name;

    @Schema(example = "Sân thảm PVC tiêu chuẩn thi đấu")
    private String description;

    @Size(max = 500)
    @Schema(example = "https://example.com/images/court1.jpg")
    private String imageUrl;

    @Size(max = 100)
    @Schema(example = "Cầu lông thảm gỗ")
    private String courtType;

    @Schema(example = "4")
    @Min(1)
    private Integer capacity;

    private Boolean openPlayEnabled;

    @Min(2)
    @jakarta.validation.constraints.Max(100)
    private Integer openPlayMaxCapacity;

    @Min(0)
    @jakarta.validation.constraints.Max(10080)
    private Integer openPlayCloseBeforeMinutes;

    @NotNull(message = "Giá giờ thường không được để trống")
    @DecimalMin(value = "0.00", message = "Giá giờ thường phải >= 0")
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Giá giờ thường tối đa 10 chữ số nguyên và 2 chữ số thập phân")
    @Schema(example = "100000.00")
    private BigDecimal pricePerHour;

    @NotNull(message = "Giá giờ cao điểm không được để trống")
    @DecimalMin(value = "0.00", message = "Giá giờ cao điểm phải >= 0")
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Giá giờ cao điểm tối đa 10 chữ số nguyên và 2 chữ số thập phân")
    @Schema(example = "150000.00")
    private BigDecimal peakPricePerHour;

    @Schema(
            description =
                    "Áp dụng giá vào bảng giá sân khi cập nhật. Bỏ trống để tự phát hiện thay đổi.")
    private Boolean applyPricing;

    @NotNull(message = "Vui lòng nhập giờ bắt đầu cao điểm")
    private java.time.LocalTime peakStartTime = java.time.LocalTime.of(17, 0);

    @NotNull(message = "Vui lòng nhập giờ kết thúc cao điểm")
    private java.time.LocalTime peakEndTime = java.time.LocalTime.of(21, 0);

    @jakarta.validation.constraints.AssertTrue(
            message = "Giờ cao điểm bắt đầu phải trước giờ kết thúc")
    public boolean isPeakTimeValid() {
        return peakStartTime != null && peakEndTime != null && peakStartTime.isBefore(peakEndTime);
    }
}
