package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DockPrivacyPolicyTest {
    @Test
    public void controllerPrivacy_inactiveWhenResumedFocusedAndNoDialog() {
        assertFalse(ExternalDisplayControlActivity.computeControllerPrivacyActive(
                true, true, false));
    }

    @Test
    public void controllerPrivacy_activeWhenPaused() {
        assertTrue(ExternalDisplayControlActivity.computeControllerPrivacyActive(
                false, true, false));
        assertTrue(ExternalDisplayControlActivity.computeControllerPrivacyActive(
                false, false, true));
    }

    @Test
    public void controllerPrivacy_activeWhenFocusLostToSystemPrompt() {
        assertTrue(ExternalDisplayControlActivity.computeControllerPrivacyActive(
                true, false, false));
    }

    @Test
    public void controllerPrivacy_inactiveWhileOwnDialogHoldsFocus() {
        assertFalse(ExternalDisplayControlActivity.computeControllerPrivacyActive(
                true, false, true));
    }

    @Test
    public void privacyActive_requiresShieldEnabled() {
        assertFalse(StreamPresentationService.computePrivacyActive(
                false, true, false, true));
        assertFalse(StreamPresentationService.computePrivacyActive(
                false, false, true, true));
    }

    @Test
    public void privacyActive_whenControllerBackgroundedOrLocked() {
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
    public void privacyInactive_whenSafeAndUnlocked() {
        assertFalse(StreamPresentationService.computePrivacyActive(
                true, false, true, false));
    }

    @Test
    public void shieldShownForPrivacyOrMissingSurfaceOrPresentation() {
        assertTrue(StreamPresentationService.shouldShowPrivacyShield(true, true, true));
        assertTrue(StreamPresentationService.shouldShowPrivacyShield(false, false, true));
        assertTrue(StreamPresentationService.shouldShowPrivacyShield(false, true, false));
        assertFalse(StreamPresentationService.shouldShowPrivacyShield(false, true, true));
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
