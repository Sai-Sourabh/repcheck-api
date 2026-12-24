package com.repcheck.api.mail;

/** Nobody's email can be sent right now: the mail service can't be reached, is broken, or refuses this server. */
public class MailDownException extends RuntimeException {

    public MailDownException(String message) {
        super(message);
    }

    public MailDownException(String message, Throwable cause) {
        super(message, cause);
    }
}
