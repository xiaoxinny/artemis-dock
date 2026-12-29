package com.limelight;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.utils.ExternalDisplayControlActivity;
import com.limelight.utils.ExternalDisplayControlActivity.PresentationState;

import org.junit.Test;

public class ExternalDisplayControlActivityLifecycleTest {
    @Test
    public void presentationSessionStaysAliveDuringLaunchAndControllerTakeover() {
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationAlive(
                PresentationState.LAUNCHING_GAME, true));
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationAlive(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS, true));
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationAlive(
                PresentationState.CONTROLLER_ACTIVE, true));
        assertFalse(ExternalDisplayControlActivity.shouldKeepPresentationAlive(
                PresentationState.ENDING, true));
        assertFalse(ExternalDisplayControlActivity.shouldKeepPresentationAlive(
                PresentationState.CONTROLLER_ACTIVE, false));
    }

    @Test
    public void controllerStopKeepsLiveSessionAliveForBackgroundReturn() {
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationOnControllerStop(
                PresentationState.LAUNCHING_GAME));
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationOnControllerStop(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS));
        assertTrue(ExternalDisplayControlActivity.shouldKeepPresentationOnControllerStop(
                PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldKeepPresentationOnControllerStop(
                PresentationState.ENDING));
        assertFalse(ExternalDisplayControlActivity.shouldKeepPresentationOnControllerStop(
                PresentationState.IDLE));
    }

    @Test
    public void exitConfirmationOnlyShownWhilePresentationSessionAlive() {
        assertTrue(ExternalDisplayControlActivity.shouldShowExitConfirmation(
                PresentationState.LAUNCHING_GAME));
        assertTrue(ExternalDisplayControlActivity.shouldShowExitConfirmation(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS));
        assertTrue(ExternalDisplayControlActivity.shouldShowExitConfirmation(
                PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldShowExitConfirmation(
                PresentationState.IDLE));
        assertFalse(ExternalDisplayControlActivity.shouldShowExitConfirmation(
                PresentationState.ENDING));
    }

    @Test
    public void controllerDestroyEndsLiveSessionUnlessGameAlreadyOwnsCleanup() {
        assertTrue(ExternalDisplayControlActivity.shouldEndPresentationOnControllerDestroy(
                PresentationState.LAUNCHING_GAME, false, false));
        assertTrue(ExternalDisplayControlActivity.shouldEndPresentationOnControllerDestroy(
                PresentationState.CONTROLLER_ACTIVE, false, false));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerDestroy(
                PresentationState.CONTROLLER_ACTIVE, true, false));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerDestroy(
                PresentationState.CONTROLLER_ACTIVE, false, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerDestroy(
                PresentationState.ENDING, false, false));
    }

    @Test
    public void gameResumeRedirectsOnlyToLiveActiveController() {
        assertTrue(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, true, PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                false, false, true, PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, true, true, PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, false, PresentationState.CONTROLLER_ACTIVE));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, true, PresentationState.LAUNCHING_GAME));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, true, PresentationState.WAITING_FOR_CONTROLLER_FOCUS));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, true, PresentationState.ENDING));
        assertFalse(ExternalDisplayControlActivity.shouldReturnGameToActiveController(
                true, false, true, PresentationState.IDLE));
    }

    @Test
    public void inactivityDimOnlyScheduledWhileWindowFocusedAndKeyboardHidden() {
        assertTrue(ExternalDisplayControlActivity.shouldScheduleInactivityDim(true, false));
        assertFalse(ExternalDisplayControlActivity.shouldScheduleInactivityDim(true, true));
        assertFalse(ExternalDisplayControlActivity.shouldScheduleInactivityDim(false, false));
        assertFalse(ExternalDisplayControlActivity.shouldScheduleInactivityDim(false, true));
    }

    @Test
    public void shouldRequestGameFocusForControllerInput_onlyOutsidePresentationMode() {
        assertTrue(ExternalDisplayControlActivity.shouldRequestGameFocusForControllerInput(
                true,
                false,
                1));

        assertFalse(ExternalDisplayControlActivity.shouldRequestGameFocusForControllerInput(
                true,
                true,
                1));
        assertFalse(ExternalDisplayControlActivity.shouldRequestGameFocusForControllerInput(
                false,
                false,
                1));
        assertFalse(ExternalDisplayControlActivity.shouldRequestGameFocusForControllerInput(
                true,
                false,
                -1));
    }

    @Test
    public void controllerTeardownKeepsLiveSessionWhenBackgroundedByOs() {
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.LAUNCHING_GAME, false, false, false));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS, false, false, false));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.CONTROLLER_ACTIVE, false, false, false));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.CONTROLLER_ACTIVE, true, false, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.CONTROLLER_ACTIVE, false, true, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.ENDING, false, false, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.IDLE, false, false, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.CONTROLLER_ACTIVE, false, false, true));
        assertFalse(ExternalDisplayControlActivity.shouldEndPresentationOnControllerTeardown(
                PresentationState.LAUNCHING_GAME, false, false, true));
    }

    @Test
    public void gameResumeReclaimsControllerDuringStartupAndRecreatesWhenDestroyed() {
        assertTrue(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, false, PresentationState.IDLE));
        assertTrue(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, true, PresentationState.CONTROLLER_ACTIVE));
        // Startup handshake: the controller is briefly behind Game while launching.
        assertTrue(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, true, PresentationState.LAUNCHING_GAME));
        assertTrue(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, true, PresentationState.WAITING_FOR_CONTROLLER_FOCUS));
        assertTrue(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, true, PresentationState.IDLE));
        assertFalse(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, false, true, PresentationState.ENDING));
        assertFalse(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                false, false, false, PresentationState.IDLE));
        assertFalse(ExternalDisplayControlActivity.shouldLaunchControllerFromGame(
                true, true, false, PresentationState.IDLE));
    }

    @Test
    public void shouldFinishWhenGameUnavailable_waitsDuringPendingLaunch() {
        assertFalse(ExternalDisplayControlActivity.shouldFinishWhenGameUnavailable(
                true,
                false));
        assertFalse(ExternalDisplayControlActivity.shouldFinishWhenGameUnavailable(
                false,
                true));
        assertTrue(ExternalDisplayControlActivity.shouldFinishWhenGameUnavailable(
                false,
                false));
    }

    @Test
    public void remoteInputActiveOnlyWhileGrabbedAndWindowFocused() {
        assertTrue(ExternalDisplayControlActivity.isRemoteInputActive(true, true));
        assertFalse(ExternalDisplayControlActivity.isRemoteInputActive(true, false));
        assertFalse(ExternalDisplayControlActivity.isRemoteInputActive(false, true));
        assertFalse(ExternalDisplayControlActivity.isRemoteInputActive(false, false));
    }

    @Test
    public void activatesControllerOnlyAfterPresentationRootHasWindowFocus() {
        assertTrue(ExternalDisplayControlActivity.shouldActivatePresentationController(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS,
                true,
                true,
                true,
                true));
        assertTrue(ExternalDisplayControlActivity.shouldActivatePresentationController(
                PresentationState.CONTROLLER_ACTIVE,
                true,
                true,
                true,
                true));
        assertFalse(ExternalDisplayControlActivity.shouldActivatePresentationController(
                PresentationState.LAUNCHING_GAME,
                true,
                true,
                true,
                true));
        assertFalse(ExternalDisplayControlActivity.shouldActivatePresentationController(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS,
                true,
                true,
                false,
                true));
        assertFalse(ExternalDisplayControlActivity.shouldActivatePresentationController(
                PresentationState.WAITING_FOR_CONTROLLER_FOCUS,
                true,
                true,
                true,
                false));
    }
}
