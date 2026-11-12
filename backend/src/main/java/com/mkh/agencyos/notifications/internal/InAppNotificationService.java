package com.mkh.agencyos.notifications.internal;

import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.notifications.InAppNotifications;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Service
class InAppNotificationService implements InAppNotifications {

    private final JdbcClient jdbc;

    InAppNotificationService(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public void notify(UUID recipient, String type, String title, String body, String linkPath, String entityType, UUID entityId) {
        jdbc.sql("""
                INSERT INTO notification (id, recipient_user_id, type, title, body, link_path, entity_type, entity_id)
                VALUES (:id, :r, :type, :title, :body, :link, :et, :eid)
                """).param("id", Ids.newId()).param("r", recipient).param("type", type).param("title", title).param("body", body)
                .param("link", linkPath).param("et", entityType).param("eid", entityId).update();
    }
}

/** The signed-in person's notification inbox. */
@RestController
@RequestMapping("/api/v1/me/notifications")
@PreAuthorize(Perm.HAS + Perm.SELF_SERVICE + Perm.END)
class NotificationController {

    record NotificationRow(UUID id, String type, String title, String body, String linkPath, Instant readAt, Instant createdAt) { }
    record Inbox(List<NotificationRow> items, long unread) { }

    private final JdbcClient jdbc;

    NotificationController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping
    Inbox inbox(@RequestParam(defaultValue = "false") boolean unreadOnly) {
        UUID me = CurrentUsers.require().id();
        List<NotificationRow> items = jdbc.sql("""
                SELECT id, type, title, body, link_path, read_at, created_at FROM notification
                WHERE recipient_user_id = :me AND (:unreadOnly = false OR read_at IS NULL)
                ORDER BY created_at DESC LIMIT 50
                """).param("me", me).param("unreadOnly", unreadOnly)
                .query((rs, n) -> new NotificationRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), rs.getTimestamp(7).toInstant())).list();
        long unread = jdbc.sql("SELECT count(*) FROM notification WHERE recipient_user_id = :me AND read_at IS NULL").param("me", me).query(Long.class).single();
        return new Inbox(items, unread);
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@PathVariable UUID id) {
        jdbc.sql("UPDATE notification SET read_at = now() WHERE id = :id AND recipient_user_id = :me AND read_at IS NULL")
                .param("id", id).param("me", CurrentUsers.require().id()).update();
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll() {
        jdbc.sql("UPDATE notification SET read_at = now() WHERE recipient_user_id = :me AND read_at IS NULL").param("me", CurrentUsers.require().id()).update();
    }
}
