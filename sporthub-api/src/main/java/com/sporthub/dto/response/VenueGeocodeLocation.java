package com.sporthub.dto.response;

import java.math.BigDecimal;

public record VenueGeocodeLocation(BigDecimal latitude, BigDecimal longitude, String displayName) {
}
