package com.repcheck.api.mail;

/** Sends one email. {@link #enabled()} is false until the server has a key and a sender address. */
public interface Mailer {

    boolean enabled();

    /** Throws when the email could not be handed over. */
    void send(String to, String subject, String text, String html);
}
