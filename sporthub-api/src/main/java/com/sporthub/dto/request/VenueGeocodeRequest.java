package com.sporthub.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.stream.Collectors;
import java.util.stream.Stream;

public record VenueGeocodeRequest(
        @NotBlank(message = "Cần nhập số nhà, tên đường.")
                @Size(min = 5, max = 255, message = "Số nhà, tên đường phải từ 5 đến 255 ký tự.")
                String street,
        @Size(max = 100) String ward,
        @Size(max = 100) String district,
        @NotBlank(message = "Cần nhập tỉnh/thành phố.")
                @Size(min = 2, max = 100, message = "Tỉnh/thành phố phải từ 2 đến 100 ký tự.")
                String city) {

    public VenueGeocodeRequest {
        street = street == null ? null : street.trim();
        ward = ward == null ? null : ward.trim();
        district = district == null ? null : district.trim();
        city = city == null ? null : city.trim();
    }

    @JsonIgnore
    @AssertTrue(message = "Cần thêm phường/xã hoặc quận/huyện để tìm vị trí.")
    public boolean isAreaProvided() {
        return (ward != null && !ward.isBlank()) || (district != null && !district.isBlank());
    }

    public String query() {
        return Stream.of(street, ward, district, city, "Vietnam")
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(", "));
    }
}
