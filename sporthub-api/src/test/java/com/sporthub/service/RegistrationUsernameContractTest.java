package com.sporthub.service;

import com.sporthub.dto.request.RegisterRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationUsernameContractTest {
    @Test
    void dtoRetainsRequiredAsciiAlphanumericFourToFiftyUsernameContract() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var r = new RegisterRequest();
            r.setFullName("Separate Name");
            r.setEmail("123@example.invalid");
            r.setPassword("Synthetic-password");
            for (String invalid : new String[] {"", "123", "test_01", "tên01", "a".repeat(51)}) {
                r.setUsername(invalid);
                assertTrue(
                        validator.validate(r).stream()
                                .anyMatch(v -> v.getPropertyPath().toString().equals("username")));
            }
            for (String valid : new String[] {"test01", "1230", "A".repeat(50)}) {
                r.setUsername(valid);
                assertTrue(validator.validate(r).isEmpty());
            }
        }
    }
}
