package com.github.blade.hvac.integration.api;

import com.github.blade.hvac.api.control.ControlSource.Origin;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The humidity a unit takes from a plugin, a screen button and a menu. */
class HumiditySetpointTest {
    private static final List<Integer> WIDE = List.of(40, 50, 60);

    @Test
    void aPluginsIsBroughtToTheNearestPreset() {
        assertEquals(40, DeviceControls.humiditySetpoint(45, WIDE, Origin.API));
        assertEquals(60, DeviceControls.humiditySetpoint(58, WIDE, Origin.API));
    }

    @Test
    void aButtonStepsBetweenPresetsThatAreFurtherApart() {
        for (Origin origin : List.of(Origin.SCREEN, Origin.MENU)) {
            assertEquals(45, DeviceControls.humiditySetpoint(45, WIDE, origin));
            assertEquals(60, DeviceControls.humiditySetpoint(65, WIDE, origin));
            assertEquals(40, DeviceControls.humiditySetpoint(35, WIDE, origin));
        }
    }
}
