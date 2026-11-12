package com.mkh.agencyos.growthpartners.internal;

import java.util.List;
import java.util.UUID;

/** Drives the portal scope and account controller from the flow test; returns plain values. */
public final class WiredPortalAccount {
    public final com.mkh.agencyos.growthpartners.PortalScope scope;
    private final PortalAccountController c;
    public WiredPortalAccount(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.files.FileStore files) {
        scope = new PortalScopeService(jdbc);
        c = new PortalAccountController(jdbc, scope, files);
    }
    public String clientName() { return c.account().client().name(); }
    public long activeProjects() { return c.dashboard().activeProjects(); }
    public long openInvoices() { return c.dashboard().openInvoices(); }
    public List<String> recentMessages() { return c.dashboard().recentMessages().stream().map(PortalAccountController.RecentMessage::body).toList(); }
    public List<String> documents() { return c.documents().stream().map(PortalAccountController.Document::fileName).toList(); }
    public byte[] document(UUID fileId) throws java.io.IOException { return c.document(fileId).getBody().getInputStream().readAllBytes(); }
}
