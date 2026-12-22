package com.limelight;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DockAutoConnectPolicyTest {
    @Test
    public void autoConnectRunsOnlyWhenAllDockGuardsPass() {
        assertTrue(PcView.shouldAutoConnectDock(
                true, true, true, false, true, 2, -1, false, false));
    }

    @Test
    public void autoConnectBlockedByPreferencesOrLifecycle() {
        assertFalse(PcView.shouldAutoConnectDock(
                false, true, true, false, true, 2, -1, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, false, true, false, true, 2, -1, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, false, false, true, 2, -1, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, true, true, 2, -1, false, false));
    }

    @Test
    public void autoConnectBlockedWithoutDisplayOrWithActiveSessionOrGuard() {
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, false, false, 2, -1, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, false, true, -1, -1, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, false, true, 2, 2, false, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, false, true, 2, -1, true, false));
        assertFalse(PcView.shouldAutoConnectDock(
                true, true, true, false, true, 2, -1, false, true));
    }
}
