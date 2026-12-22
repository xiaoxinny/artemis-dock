package com.limelight.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationPermissionHelperTest {
    @Test
    public void requestsPostNotificationsOnlyOnAndroid13PlusWhenNeeded() {
        assertTrue(DockNotificationPermission.shouldRequestNotificationPermission(33, false, false));
        assertTrue(DockNotificationPermission.shouldRequestNotificationPermission(36, false, false));
        assertFalse(DockNotificationPermission.shouldRequestNotificationPermission(32, false, false));
        assertFalse(DockNotificationPermission.shouldRequestNotificationPermission(33, true, false));
        assertFalse(DockNotificationPermission.shouldRequestNotificationPermission(33, false, true));
    }
}
