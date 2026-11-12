package com.mkh.agencyos.notifications;

import java.util.UUID;

public interface InAppNotifications {
    void notify(UUID recipientUserId, String type, String title, String body, String linkPath, String entityType, UUID entityId);
}
