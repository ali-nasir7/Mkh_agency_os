package com.mkh.agencyos.notifications;

/** Queues an email in the caller's transaction; a scheduler sends it with retries (docs/01 §6.4). */
public interface EmailOutbox {
    void enqueue(EmailMessage message);
}
