package com.sporthub.exception;

public class VenueGeocoderUnavailableException extends RuntimeException {
    public VenueGeocoderUnavailableException(Exception cause) {
        super("Dịch vụ tìm địa chỉ không khả dụng.", cause);
    }
}
