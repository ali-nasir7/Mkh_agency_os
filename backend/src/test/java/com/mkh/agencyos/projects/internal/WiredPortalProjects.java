package com.mkh.agencyos.projects.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Drives the package-private portal project controller from the flow test; returns plain values. */
public final class WiredPortalProjects {
    private final PortalProjectController c;
    public WiredPortalProjects(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.growthpartners.PortalScope scope,
                                 com.mkh.agencyos.files.FileStore files, com.mkh.agencyos.notifications.InAppNotifications n, com.mkh.agencyos.audit.AuditTrail a) {
        c = new PortalProjectController(jdbc, scope, files, n, a);
    }
    public List<UUID> list() { return c.list().stream().map(PortalProjectController.ProjectCard::id).toList(); }
    public Map<String, List<String>> view(UUID id) {
        var v = c.detail(id);
        return Map.of("tasks", v.tasks().stream().map(PortalProjectController.Task::title).toList(),
                "deliverables", v.deliverables().stream().map(PortalProjectController.Deliverable::title).toList(),
                "documents", v.documents().stream().map(PortalProjectController.Document::fileName).toList(),
                "messages", v.messages().stream().map(PortalProjectController.Message::body).toList(),
                "milestones", v.milestones().stream().map(PortalProjectController.Milestone::title).toList());
    }
    public void message(UUID id, String body) { c.message(id, new PortalProjectController.MessageWrite(body)); }
    public byte[] download(UUID id, UUID fileId) throws java.io.IOException { return c.download(id, fileId).getBody().getInputStream().readAllBytes(); }
}
