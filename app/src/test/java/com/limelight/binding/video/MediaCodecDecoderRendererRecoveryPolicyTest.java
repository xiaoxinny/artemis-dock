package com.limelight.binding.video;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MediaCodecDecoderRendererRecoveryPolicyTest {
    @Test
    public void defersRecoveryWhenOutputSurfaceIsMissing() {
        assertTrue(MediaCodecDecoderRenderer.shouldDeferCodecRecoveryForMissingSurface(false));
    }

    @Test
    public void allowsRecoveryWhenOutputSurfaceIsValid() {
        assertFalse(MediaCodecDecoderRenderer.shouldDeferCodecRecoveryForMissingSurface(true));
    }
}
