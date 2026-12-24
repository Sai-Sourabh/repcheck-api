package com.repcheck.api.mail;

/** Sends one email. {@link #enabled()} is false until the server has a key and a sender address. */
public interface Mailer {

    boolean enabled();

    /**
     * Throws when the email could not be handed over: {@link MailDownException} when no email can be sent at all,
     * anything else when it is this one, such as an address that can't exist.
     */
    void send(String to, String subject, String text, String html);
}
