package com.sporthub.service.mail;

/** Deliberately excludes provider messages, failed-message maps and original causes. */
public final class MailDeliveryException extends RuntimeException {
    public enum Failure { CONFIGURATION, AUTHENTICATION, CONNECTION, DELIVERY }

    private final Failure failure;

    public MailDeliveryException(Failure failure) {
        super("Outbound email failed: " + failure.name(), null, false, true);
        this.failure = failure;
    }

    public Failure getFailure() { return failure; }
}
