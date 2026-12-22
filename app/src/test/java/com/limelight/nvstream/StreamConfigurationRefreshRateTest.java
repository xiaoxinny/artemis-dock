package com.limelight.nvstream;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class StreamConfigurationRefreshRateTest {
    @Test
    public void nearIntegerDisplayModeRatesRoundToWholeFps() {
        assertEquals(60, StreamConfiguration.encodeRefreshRate(60.000004f));
        assertEquals(90, StreamConfiguration.encodeRefreshRate(90.00001f));
        assertEquals(120, StreamConfiguration.encodeRefreshRate(119.99999f));
        assertEquals(240, StreamConfiguration.encodeRefreshRate(240.00002f));
    }

    @Test
    public void fractionalDisplayRatesRemainMilliFps() {
        assertEquals(59940, StreamConfiguration.encodeRefreshRate(59.94f));
        assertEquals(29970, StreamConfiguration.encodeRefreshRate(29.97f));
        assertEquals(23976, StreamConfiguration.encodeRefreshRate(23.976f));
        assertEquals(119880, StreamConfiguration.encodeRefreshRate(119.88f));
    }

}
