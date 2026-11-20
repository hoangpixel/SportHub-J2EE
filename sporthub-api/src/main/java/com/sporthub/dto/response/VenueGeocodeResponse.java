package com.sporthub.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record VenueGeocodeResponse(VenueGeocodeLocation location) {
}
