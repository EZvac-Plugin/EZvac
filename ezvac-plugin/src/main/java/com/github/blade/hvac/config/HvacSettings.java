package com.github.blade.hvac.config;

import com.github.blade.hvac.model.Tier;
import org.bukkit.configuration.file.FileConfiguration;
import java.util.Objects;
import java.util.function.Consumer;

/** Immutable, validated runtime tuning. */
public record HvacSettings(
        long controllerPeriodTicks,
        long savePeriodTicks,
        long displayPeriodTicks,
        double coolingStartAboveF,
        double heatingStartBelowF,
        double coolingStopBelowF,
        double heatingStopAboveF,
        long minimumRunTicks,
        long minimumOffTicks,
        double minimumTargetF,
        double maximumTargetF,
        double poolMinimumTargetF,
        double poolMaximumTargetF,
        double coolingRateFPerHour,
        double heatingRateFPerHour,
        double idleDriftFPerHour,
        double activeLeakFPerHour,
        double maximumSystemCapacity,
        double variableApproachBandF,
        double variableMinimumCapacity,
        double variableMinimumRpm,
        double variableMaximumRpm,
        double variableEcoMaximumRpm,
        double variableTurboMaximumRpm,
        double variableRampUpRpmPerSecond,
        double variableRampDownRpmPerSecond,
        int airflowCoreRange,
        int airflowMaximumRange,
        int airflowNodesPerTick,
        int airflowMaximumCells,
        boolean audioEnabled,
        double audioRadiusBlocks,
        long humRefreshTicks,
        TemperatureUnit units,
        double singleStageCapacity,
        double twoStageCapacity,
        double twoStageLow,
        String fullStar,
        String emptyStar,
        boolean unloadedDevices
) {
    public HvacSettings {
        requirePositive("controller.period-ticks", controllerPeriodTicks);
        requirePositive("controller.save-period-ticks", savePeriodTicks);
        requirePositive("controller.display-period-ticks", displayPeriodTicks);
        requireNonNegative("controller.cooling-start-above-f", coolingStartAboveF);
        requireNonNegative("controller.heating-start-below-f", heatingStartBelowF);
        requireNonNegative("controller.cooling-stop-below-f", coolingStopBelowF);
        requireNonNegative("controller.heating-stop-above-f", heatingStopAboveF);
        requireNonNegative("controller.minimum-run-ticks", minimumRunTicks);
        requireNonNegative("controller.minimum-off-ticks", minimumOffTicks);
        if (!Double.isFinite(minimumTargetF) || !Double.isFinite(maximumTargetF)
                || minimumTargetF >= maximumTargetF) {
            throw new IllegalArgumentException("temperature target bounds are invalid");
        }
        if (!Double.isFinite(poolMinimumTargetF) || !Double.isFinite(poolMaximumTargetF)
                || poolMinimumTargetF >= poolMaximumTargetF) {
            throw new IllegalArgumentException("pool temperature target bounds are invalid");
        }
        requirePositiveFinite("temperature.cooling-f-per-minecraft-hour", coolingRateFPerHour);
        requirePositiveFinite("temperature.heating-f-per-minecraft-hour", heatingRateFPerHour);
        requireNonNegative("temperature.idle-drift-f-per-minecraft-hour", idleDriftFPerHour);
        requireNonNegative("temperature.active-leak-f-per-minecraft-hour", activeLeakFPerHour);
        requirePositiveFinite("temperature.maximum-group-capacity", maximumSystemCapacity);
        requirePositiveFinite("performance.variable-speed.approach-band-f", variableApproachBandF);
        if (!Double.isFinite(variableMinimumCapacity) || variableMinimumCapacity <= 0.0
                || variableMinimumCapacity >= 1.0) {
            throw new IllegalArgumentException(
                    "performance.variable-speed.minimum-capacity must be between 0 and 1");
        }
        requirePositiveFinite("performance.variable-speed.minimum-rpm", variableMinimumRpm);
        requirePositiveFinite("performance.variable-speed.maximum-rpm", variableMaximumRpm);
        if (variableMaximumRpm <= variableMinimumRpm) {
            throw new IllegalArgumentException(
                    "performance.variable-speed.maximum-rpm must exceed minimum-rpm");
        }
        requirePositiveFinite("performance.variable-speed.eco-maximum-rpm",
                variableEcoMaximumRpm);
        requirePositiveFinite("performance.variable-speed.turbo-maximum-rpm",
                variableTurboMaximumRpm);
        if (variableEcoMaximumRpm <= variableMinimumRpm
                || variableEcoMaximumRpm >= variableMaximumRpm) {
            throw new IllegalArgumentException(
                    "eco-maximum-rpm must be between minimum-rpm and normal maximum-rpm");
        }
        if (variableTurboMaximumRpm <= variableMaximumRpm) {
            throw new IllegalArgumentException(
                    "turbo-maximum-rpm must exceed normal maximum-rpm");
        }
        requirePositiveFinite("performance.variable-speed.ramp-up-rpm-per-second",
                variableRampUpRpmPerSecond);
        requirePositiveFinite("performance.variable-speed.ramp-down-rpm-per-second",
                variableRampDownRpmPerSecond);
        if (airflowCoreRange < 0 || airflowMaximumRange <= airflowCoreRange) {
            throw new IllegalArgumentException("airflow ranges are invalid");
        }
        if (airflowMaximumRange > 127) {
            throw new IllegalArgumentException("airflow.maximum-range must be at most 127");
        }
        if (airflowNodesPerTick <= 0 || airflowMaximumCells <= 0) {
            throw new IllegalArgumentException("airflow budgets must be positive");
        }
        requirePositiveFinite("audio.radius-blocks", audioRadiusBlocks);
        requirePositive("audio.hum-refresh-ticks", humRefreshTicks);
        Objects.requireNonNull(units, "units");
        requireShare("performance.tiers.single-stage.capacity", singleStageCapacity);
        requireShare("performance.tiers.two-stage.capacity", twoStageCapacity);
        requireShare("performance.tiers.two-stage.low-stage", twoStageLow);
        if (fullStar == null || fullStar.isEmpty() || emptyStar == null || emptyStar.isEmpty())
            throw new IllegalArgumentException("displays.stars.full and empty must not be empty");
    }

    /**
     * What a running unit of this tier delivers flat out (3.1): the budget
     * tiers a little less, variable-speed the full capacity units always had.
     */
    public double tierCapacity(Tier tier) {
        return switch (tier) {
            case SINGLE_STAGE -> singleStageCapacity;
            case TWO_STAGE -> twoStageCapacity;
            case VARIABLE -> 1.0;
        };
    }

    /** "★★☆". */
    public String stars(Tier tier) {
        return tier.stars(fullStar, emptyStar);
    }

    public static HvacSettings load(FileConfiguration config) {
        return load(config, warning -> { throw new IllegalArgumentException(warning); });
    }

    /** On a running server, what /hvac quicksettings says (BETA 1.0 Pilot 4); config.yml's value otherwise. */
    @Override
    public TemperatureUnit units() { return ServerSwitches.units(units); }

    /** On a running server, what /hvac quicksettings says (BETA 1.0 Pilot 4); config.yml's value otherwise. */
    @Override
    public boolean audioEnabled() { return ServerSwitches.sounds(audioEnabled); }

    /** As {@link #load(FileConfiguration)}, except that an unknown {@code units} is a warning, not a failure. */
    public static HvacSettings load(FileConfiguration config, Consumer<String> warn) {
        HvacSettings defaults = defaults();
        return new HvacSettings(
                config.getLong("controller.period-ticks", defaults.controllerPeriodTicks),
                config.getLong("controller.save-period-ticks", defaults.savePeriodTicks),
                config.getLong("controller.display-period-ticks", defaults.displayPeriodTicks),
                config.getDouble("controller.cooling-start-above-f", defaults.coolingStartAboveF),
                config.getDouble("controller.heating-start-below-f", defaults.heatingStartBelowF),
                config.getDouble("controller.cooling-stop-below-f", defaults.coolingStopBelowF),
                config.getDouble("controller.heating-stop-above-f", defaults.heatingStopAboveF),
                config.getLong("controller.minimum-run-ticks", defaults.minimumRunTicks),
                config.getLong("controller.minimum-off-ticks", defaults.minimumOffTicks),
                config.getDouble("temperature.minimum-target-f", defaults.minimumTargetF),
                config.getDouble("temperature.maximum-target-f", defaults.maximumTargetF),
                config.getDouble("temperature.pool-minimum-target-f", defaults.poolMinimumTargetF),
                config.getDouble("temperature.pool-maximum-target-f", defaults.poolMaximumTargetF),
                config.getDouble("temperature.cooling-f-per-minecraft-hour", defaults.coolingRateFPerHour),
                config.getDouble("temperature.heating-f-per-minecraft-hour", defaults.heatingRateFPerHour),
                config.getDouble("temperature.idle-drift-f-per-minecraft-hour", defaults.idleDriftFPerHour),
                config.getDouble("temperature.active-leak-f-per-minecraft-hour", defaults.activeLeakFPerHour),
                config.getDouble("temperature.maximum-group-capacity", defaults.maximumSystemCapacity),
                config.getDouble("performance.variable-speed.approach-band-f", defaults.variableApproachBandF),
                config.getDouble("performance.variable-speed.minimum-capacity", defaults.variableMinimumCapacity),
                config.getDouble("performance.variable-speed.minimum-rpm", defaults.variableMinimumRpm),
                config.getDouble("performance.variable-speed.maximum-rpm", defaults.variableMaximumRpm),
                config.getDouble("performance.variable-speed.eco-maximum-rpm",
                        defaults.variableEcoMaximumRpm),
                config.getDouble("performance.variable-speed.turbo-maximum-rpm",
                        defaults.variableTurboMaximumRpm),
                config.getDouble("performance.variable-speed.ramp-up-rpm-per-second",
                        defaults.variableRampUpRpmPerSecond),
                config.getDouble("performance.variable-speed.ramp-down-rpm-per-second",
                        defaults.variableRampDownRpmPerSecond),
                config.getInt("airflow.core-range", defaults.airflowCoreRange),
                config.getInt("airflow.maximum-range", defaults.airflowMaximumRange),
                config.getInt("airflow.nodes-per-tick", defaults.airflowNodesPerTick),
                config.getInt("airflow.maximum-cells-per-system", defaults.airflowMaximumCells),
                config.getBoolean("audio.enabled", defaults.audioEnabled),
                config.getDouble("audio.radius-blocks", defaults.audioRadiusBlocks),
                // audio.hum-volume and audio.hum-pitch are no longer read: the hum is a line in audio.sounds.
                config.getLong("audio.hum-refresh-ticks", defaults.humRefreshTicks),
                TemperatureUnit.load(config, warn),
                config.getDouble("performance.tiers.single-stage.capacity", defaults.singleStageCapacity),
                config.getDouble("performance.tiers.two-stage.capacity", defaults.twoStageCapacity),
                config.getDouble("performance.tiers.two-stage.low-stage", defaults.twoStageLow),
                config.getString("displays.stars.full", defaults.fullStar),
                config.getString("displays.stars.empty", defaults.emptyStar),
                config.getBoolean("simulation.unloaded-devices", defaults.unloadedDevices)
        );
    }

    public static HvacSettings defaults() {
        return new HvacSettings(20, 600, 60,
                1.0, 1.0, 0.3, 0.3, 300, 200,
                60.0, 85.0, 75.0, 104.0, 3.75, 5.0, 1.25, 0.50, 2.0,
                3.0, 0.40, 1_200.0, 3_600.0, 2_400.0, 4_200.0, 900.0, 1_200.0,
                15, 30, 4_000, 200_000,
                true, 25.0, 60, TemperatureUnit.F,
                0.70, 0.85, 0.65,
                "★", "☆", true);
    }

    /**
     * Water is comfortable over a different span than air: a pool that would be
     * a pleasant room is cold to swim in, and a hot tub would be unliveable as
     * a room. The bound that applies is a property of the thermostat, so it
     * never has to be inferred from whatever the system happens to be wired to.
     */
    public double clampTarget(double value, boolean pool) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("target temperature must be finite");
        double minimum = pool ? poolMinimumTargetF : minimumTargetF;
        double maximum = pool ? poolMaximumTargetF : maximumTargetF;
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static void requireShare(String name, double value) {
        if (!Double.isFinite(value) || value <= 0.0 || value > 1.0)
            throw new IllegalArgumentException(name + " must be above 0 and at most 1");
    }

    private static void requirePositive(String name, long value) {
        if (value <= 0) throw new IllegalArgumentException(name + " must be positive");
    }

    private static void requireNonNegative(String name, long value) {
        if (value < 0) throw new IllegalArgumentException(name + " must be non-negative");
    }

    private static void requireNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0)
            throw new IllegalArgumentException(name + " must be non-negative and finite");
    }

    private static void requirePositiveFinite(String name, double value) {
        if (!Double.isFinite(value) || value <= 0.0)
            throw new IllegalArgumentException(name + " must be positive and finite");
    }
}
