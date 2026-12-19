package com.sporthub.exception;

public class GoogleAuthenticationException
        extends org.springframework.security.authentication.BadCredentialsException {
    public GoogleAuthenticationException(String message) {
        super(message);
    }
}
