package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DockPrivacyPolicyTest {
    @Test
    public void privacyActive_requiresShieldEnabled() {
        assertFalse(StreamPresentationService.computePrivacyActive(
                false, true, false, true));
        assertFalse(StreamPresentationService.computePrivacyActive(
                false, false, true, true));
    }

    @Test
    public void privacyActive_forSensitiveForegroundOrLockedScreen() {
        assertTrue(StreamPresentationService.computePrivacyActive(
                true, true, true, false));
        assertTrue(StreamPresentationService.computePrivacyActive(
                true, false, false, false));
        assertTrue(StreamPresentationService.computePrivacyActive(
                true, false, true, true));
        assertTrue(StreamPresentationService.computePrivacyActive(
                true, false, false, true));
    }

    @Test
    public void privacyInactive_forOrdinaryAppsAndNotificationShade() {
        assertFalse(StreamPresentationService.computePrivacyActive(
                true, false, true, false));
    }

    @Test
    public void sensitiveForeground_classifiesAuthenticatorAndSecurityPrompts() {
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.google.android.apps.authenticator2"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.authy.authy"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.x8bit.bitwarden"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.google.android.permissioncontroller"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.android.permissioncontroller"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.oplus.securitypermission"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.google.android.packageinstaller"));
        assertTrue(StreamPresentationService.isSensitiveForegroundPackage(
                "com.oplus.biometric"));
    }

    @Test
    public void sensitiveForeground_ignoresOrdinaryAppsShadeAndLaunchers() {
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(null));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(""));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(
                "com.android.systemui"));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(
                "com.android.launcher"));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(
                "com.android.chrome"));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(
                "com.google.android.youtube"));
        assertFalse(StreamPresentationService.isSensitiveForegroundPackage(
                "com.xiaoxin.artemisdock"));
    }

    @Test
    public void embeddedShieldShownForPrivacyOrMissingSurface() {
        assertTrue(StreamPresentationService.shouldShowEmbeddedShield(true, true));
        assertTrue(StreamPresentationService.shouldShowEmbeddedShield(true, false));
        assertTrue(StreamPresentationService.shouldShowEmbeddedShield(false, false));
        assertFalse(StreamPresentationService.shouldShowEmbeddedShield(false, true));
    }

    @Test
    public void recoveryBackoffIsBounded() {
        assertEquals(200L, StreamPresentationService.recoveryBackoffMs(0));
        assertEquals(200L, StreamPresentationService.recoveryBackoffMs(1));
        assertEquals(500L, StreamPresentationService.recoveryBackoffMs(2));
        assertEquals(1000L, StreamPresentationService.recoveryBackoffMs(3));
        assertEquals(2000L, StreamPresentationService.recoveryBackoffMs(4));
        assertEquals(2000L, StreamPresentationService.recoveryBackoffMs(20));
    }
}
