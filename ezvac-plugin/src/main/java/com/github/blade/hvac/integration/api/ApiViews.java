package com.github.blade.hvac.integration.api;

import com.github.blade.hvac.api.ColdStorage;
import com.github.blade.hvac.api.Wind;
import com.github.blade.hvac.config.WindSettings;
import com.github.blade.hvac.model.Freezer;
import com.github.blade.hvac.model.Fridge;
import com.github.blade.hvac.model.FridgeFreezer;
import com.github.blade.hvac.model.MiniFridge;
import com.github.blade.hvac.model.Refrigerator;
import com.github.blade.hvac.simulation.WindModel;
import com.github.blade.hvac.api.AirQuality;
import com.github.blade.hvac.api.ClimateReading;
import com.github.blade.hvac.api.ClimateUnitView;
import com.github.blade.hvac.api.EquipmentView;
import com.github.blade.hvac.api.InstrumentView;
import com.github.blade.hvac.api.Position;
import com.github.blade.hvac.api.SeasonView;
import com.github.blade.hvac.api.ThermostatView;
import com.github.blade.hvac.api.VentView;
import com.github.blade.hvac.api.SystemSize;
import com.github.blade.hvac.api.WeatherStationView;
import com.github.blade.hvac.model.WeatherStation;
import com.github.blade.hvac.simulation.Forecast;
import com.github.blade.hvac.simulation.SizingModel;
import com.github.blade.hvac.api.event.EquipmentStateChangeEvent;
import com.github.blade.hvac.config.AirQualitySettings;
import com.github.blade.hvac.model.AirPurifier;
import com.github.blade.hvac.model.BlockKey;
import com.github.blade.hvac.model.ClimateUnit;
import com.github.blade.hvac.model.ClimateVent;
import com.github.blade.hvac.model.Dehumidifier;
import com.github.blade.hvac.model.EquipmentType;
import com.github.blade.hvac.model.EquipmentUnit;
import com.github.blade.hvac.model.OperatingMode;
import com.github.blade.hvac.model.OperatingProfile;
import com.github.blade.hvac.model.RpmMonitor;
import com.github.blade.hvac.model.Sensor;
import com.github.blade.hvac.model.SensorHub;
import com.github.blade.hvac.model.SettingsPanel;
import com.github.blade.hvac.model.SystemId;
import com.github.blade.hvac.model.Thermometer;
import com.github.blade.hvac.model.Thermostat;
import com.github.blade.hvac.service.AirflowService;
import com.github.blade.hvac.service.HvacController;
import com.github.blade.hvac.simulation.AirQualityIndex;
import com.github.blade.hvac.simulation.AirQualityModel;
import com.github.blade.hvac.simulation.Psychrometrics;
import com.github.blade.hvac.simulation.Seasons;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * Turns EZvac's own objects into the public API's views (2.1). The
 * API never sees an internal type, so the internals can keep changing.
 */
public final class ApiViews {
    private ApiViews() {}

    public static Position position(BlockKey key) {
        return new Position(key.worldId(), key.x(), key.y(), key.z());
    }

    public static ThermostatView.Mode mode(OperatingMode mode) {
        return switch (mode) {
            case COOLING -> ThermostatView.Mode.COOLING;
            case HEATING -> ThermostatView.Mode.HEATING;
            case IDLE -> ThermostatView.Mode.IDLE;
        };
    }

    /** A thermostat as the API shows it; its unit counts come from the controller. */
    public static ThermostatView thermostat(Thermostat thermostat, HvacController.SystemStatus status) {
        return thermostat(thermostat, status, null);
    }

    /** The same, with the room's air when air quality is on (API 1.5). */
    public static ThermostatView thermostat(Thermostat thermostat, HvacController.SystemStatus status,
                                            AirQualitySettings air) {
        return thermostat(thermostat, status, air, OperatingProfile.NORMAL);
    }

    /** The same, with its system's profile (API 1.7), which a settings panel may hold instead of it. */
    public static ThermostatView thermostat(Thermostat thermostat, HvacController.SystemStatus status,
                                            AirQualitySettings air, OperatingProfile profile) {
        double humidity = !thermostat.pool() && thermostat.hasRoomDewPoint()
                ? Psychrometrics.relativeHumidity(thermostat.roomF(), thermostat.roomDewPointF()) : Double.NaN;
        return new ThermostatView(thermostat.id(), thermostat.system().key(), position(thermostat.position()),
                thermostat.roomF(), thermostat.targetF(), mode(thermostat.mode()), thermostat.enabled(),
                thermostat.pool(), humidity, status == null ? 0 : status.running(),
                status == null ? 0 : status.equipment(),
                thermostat.pool() ? Optional.empty() : airQuality(thermostat.roomAir(), air),
                thermostat.enabled() && thermostat.waitingOnUnits() != null,
                ThermostatView.Profile.valueOf(profile.name()), thermostat.mini(),
                thermostat.attention().stream().map(each -> ThermostatView.Attention.valueOf(each.name())).toList(),
                thermostat.modeSinceMillis() > 0L
                        ? Optional.of(Instant.ofEpochMilli(thermostat.modeSinceMillis())) : Optional.empty(),
                lastRun(thermostat), thermostat.position().isChunkLoaded());
    }

    /** A thermostat's last finished heating or cooling run (API 1.13), or empty. */
    static Optional<ThermostatView.Run> lastRun(Thermostat thermostat) {
        if (thermostat.lastRunMode() == OperatingMode.IDLE || thermostat.lastRunStartMillis() <= 0L
                || thermostat.lastRunEndMillis() < thermostat.lastRunStartMillis()) return Optional.empty();
        return Optional.of(new ThermostatView.Run(mode(thermostat.lastRunMode()),
                Instant.ofEpochMilli(thermostat.lastRunStartMillis()),
                Instant.ofEpochMilli(thermostat.lastRunEndMillis())));
    }

    /** A weather station and its forecast (API 1.6); an empty forecast while it isn't forecasting. */
    public static WeatherStationView weatherStation(WeatherStation station, double outdoorF, List<Forecast.Day> days) {
        return weatherStation(station, outdoorF, days, 100, 20);
    }

    /** The same, with the area it measures (API 1.7): its coverage on a map. */
    public static WeatherStationView weatherStation(WeatherStation station, double outdoorF, List<Forecast.Day> days,
                                                    int areaRadius, int areaHeight) {
        return weatherStation(station, outdoorF, days, areaRadius, areaHeight, Wind.CALM, Optional.empty());
    }

    /** The same, with the wind and air over its area right now (API 1.8). */
    public static WeatherStationView weatherStation(WeatherStation station, double outdoorF, List<Forecast.Day> days,
                                                    int areaRadius, int areaHeight, Wind wind,
                                                    Optional<AirQuality> air) {
        List<WeatherStationView.ForecastDay> forecast = new ArrayList<>(days.size());
        for (Forecast.Day day : days)
            forecast.add(new WeatherStationView.ForecastDay(day.ahead(), day.highF(), day.lowF(),
                    WeatherStationView.Sky.valueOf(day.sky().name()), day.rainChance(), day.thunderChance(),
                    day.wind() == null ? Optional.empty() : Optional.of(windDay(day.wind())),
                    day.pollen(), day.note(), day.aqi()));
        return new WeatherStationView(station.label(), position(station.position()), station.enabled(),
                station.intact(), station.strikes(), outdoorF, forecast, areaRadius, areaHeight, wind, air);
    }

    /** A system's size and what it needs (API 1.6), from its cooling and heating assessments. */
    public static SystemSize systemSize(SystemId system, SizingModel.Assessment cooling,
                                        SizingModel.Assessment heating, Map<SystemId, Integer> contacts) {
        Map<String, Integer> touching = new TreeMap<>();
        contacts.forEach((other, faces) -> touching.merge(other.key(), faces, Integer::sum));
        return new SystemSize(system.key(), cooling.size(), cooling.water(), cooling.openings(), cooling.openness(),
                cooling.required(), cooling.installed(), heating.required(), heating.installed(), touching);
    }

    public static ClimateUnitView climateUnit(ClimateUnit unit) {
        return climateUnit(unit, null);
    }

    public static ClimateUnitView climateUnit(ClimateUnit unit, AirQualitySettings air) {
        ClimateUnitView.Kind kind = switch (unit.kind()) {
            case DEHUMIDIFIER -> ClimateUnitView.Kind.DEHUMIDIFIER;
            case HUMIDIFIER -> ClimateUnitView.Kind.HUMIDIFIER;
            case AIR_PURIFIER -> ClimateUnitView.Kind.AIR_PURIFIER;
            case FRIDGE -> ClimateUnitView.Kind.FRIDGE;
            case FREEZER -> ClimateUnitView.Kind.DEEP_FREEZER;
            case FRIDGE_FREEZER -> ClimateUnitView.Kind.REFRIGERATOR;
            case MINI_FRIDGE -> ClimateUnitView.Kind.MINI_FRIDGE;
        };
        ClimateUnitView.State state = switch (unit.state()) {
            case OFF -> ClimateUnitView.State.OFF;
            case IDLE -> ClimateUnitView.State.IDLE;
            case RUNNING -> ClimateUnitView.State.RUNNING;
            case EMPTYING -> ClimateUnitView.State.EMPTYING;
            case NO_FILTER -> ClimateUnitView.State.NO_FILTER;
            case FILTER_SPENT -> ClimateUnitView.State.FILTER_SPENT;
        };
        return new ClimateUnitView(unit.label(), kind, position(unit.position()), unit.lastHumidity(),
                unit.setpoint(), unit.powered(), state, unit instanceof Dehumidifier dry ? dry.tank() : 0.0,
                unit instanceof AirPurifier purifier ? OptionalDouble.of(purifier.filter()) : OptionalDouble.empty(),
                airQuality(unit.lastAir(), air),
                unit instanceof AirPurifier purifier ? Optional.of(fan(purifier.mode())) : Optional.empty(),
                unit instanceof AirPurifier purifier ? Optional.of(fan(purifier.speed())) : Optional.empty(),
                unit instanceof Refrigerator cold && Double.isFinite(cold.insideF())
                        ? OptionalDouble.of(cold.insideF()) : OptionalDouble.empty(),
                unit instanceof Refrigerator cold ? Optional.of(cold(cold)) : Optional.empty(),
                unit.unit().isChunkLoaded());
    }

    /** A refrigeration appliance's door, frost, defrost, a refrigerator's fridge and a mini fridge's chiller (1.12). */
    static ColdStorage cold(Refrigerator cold) {
        var freezer = cold instanceof Freezer f ? f : null;
        var both = cold instanceof FridgeFreezer f ? f : null;
        var mini = cold instanceof MiniFridge m ? m : null;
        int barrels = cold instanceof Fridge fridge ? fridge.barrels() : both != null ? 2 : 1;
        return new ColdStorage(cold.doorOpen(),
                freezer == null ? OptionalDouble.empty() : OptionalDouble.of(freezer.frost()),
                freezer != null && freezer.defrosting(), freezer != null && freezer.autoDefrost(),
                both != null && Double.isFinite(both.fridgeInsideF()) ? OptionalDouble.of(both.fridgeInsideF())
                        : OptionalDouble.empty(),
                both == null ? OptionalInt.empty() : OptionalInt.of(both.fridgeSetpoint()),
                mini != null && Double.isFinite(mini.chillerF()) ? OptionalDouble.of(mini.chillerF())
                        : OptionalDouble.empty(), barrels);
    }

    private static ClimateUnitView.Fan fan(AirPurifier.Mode mode) {
        return switch (mode) {
            case LOW -> ClimateUnitView.Fan.LOW;
            case MEDIUM -> ClimateUnitView.Fan.MEDIUM;
            case HIGH -> ClimateUnitView.Fan.HIGH;
            case AUTO -> ClimateUnitView.Fan.AUTO;
        };
    }

    /** Air as the API shows it; empty when it isn't known or air quality is off. */
    public static Optional<AirQuality> airQuality(AirQualityModel.Air air, AirQualitySettings settings) {
        if (settings == null || !settings.enabled() || !air.known()) return Optional.empty();
        int aqi = AirQualityIndex.aqi(air);
        AirQuality.Band band = switch (AirQualityIndex.Band.of(aqi)) {
            case GOOD -> AirQuality.Band.GOOD;
            case MODERATE -> AirQuality.Band.MODERATE;
            case SENSITIVE -> AirQuality.Band.UNHEALTHY_FOR_SENSITIVE_GROUPS;
            case UNHEALTHY -> AirQuality.Band.UNHEALTHY;
            case VERY_UNHEALTHY -> AirQuality.Band.VERY_UNHEALTHY;
            case HAZARDOUS -> AirQuality.Band.HAZARDOUS;
        };
        AirQuality.Pollutant dominant = AirQualityIndex.dominant(air) == AirQualityIndex.Pollutant.PM10
                ? AirQuality.Pollutant.PM10 : AirQuality.Pollutant.PM25;
        AirQuality.PollenLevel pollen = switch (AirQualityIndex.PollenLevel.of(air.pollen(), settings.pollenLevels())) {
            case LOW -> AirQuality.PollenLevel.LOW;
            case MODERATE -> AirQuality.PollenLevel.MODERATE;
            case HIGH -> AirQuality.PollenLevel.HIGH;
            case VERY_HIGH -> AirQuality.PollenLevel.VERY_HIGH;
        };
        return Optional.of(new AirQuality(air.pm25(), air.pm10(), air.pollen(), aqi, band, dominant, pollen));
    }

    public static SeasonView.Season season(Seasons.Season season) {
        return switch (season) {
            case SPRING -> SeasonView.Season.SPRING;
            case SUMMER -> SeasonView.Season.SUMMER;
            case AUTUMN -> SeasonView.Season.AUTUMN;
            case WINTER -> SeasonView.Season.WINTER;
        };
    }

    public static EquipmentStateChangeEvent.Kind equipment(EquipmentType type) {
        return switch (type) {
            case HEAT_PUMP -> EquipmentStateChangeEvent.Kind.HEAT_PUMP;
            case AIR_CONDITIONER -> EquipmentStateChangeEvent.Kind.AIR_CONDITIONER;
            case FURNACE -> EquipmentStateChangeEvent.Kind.FURNACE;
            case BOILER -> EquipmentStateChangeEvent.Kind.BOILER;
            case POOL_HEAT_PUMP -> EquipmentStateChangeEvent.Kind.POOL_HEAT_PUMP;
        };
    }

    /** A reading as the API shows it: the same numbers as the HUD and /hvac temperature. */
    public static ClimateReading reading(Position at, AirflowService.TemperatureReading reading,
                                         Optional<SeasonView.Season> season) {
        return reading(at, reading, season, null);
    }

    /** The same, with the air at the spot when air quality is on (API 1.5). */
    public static ClimateReading reading(Position at, AirflowService.TemperatureReading reading,
                                         Optional<SeasonView.Season> season, AirQualitySettings air) {
        return reading(at, reading, season, air, null);
    }

    /** The same, with the wind felt at the spot (API 1.5). */
    public static ClimateReading reading(Position at, AirflowService.TemperatureReading reading,
                                         Optional<SeasonView.Season> season, AirQualitySettings air,
                                         WindSettings wind) {
        boolean conditioned = reading.system() != null && reading.thermostat() != null;
        return new ClimateReading(at, reading.localF(), reading.feelsLikeF(), reading.humidity(), reading.outdoorF(),
                reading.water(), reading.weather(), season,
                conditioned ? Optional.of(reading.thermostat().id()) : Optional.empty(),
                conditioned ? Optional.of(reading.system().key()) : Optional.empty(),
                conditioned ? reading.influence() : 0.0, airQuality(reading.air(), air),
                wind(reading.windMs(), reading.windFromDegrees(), wind));
    }

    /** The wind as the API shows it; calm with wind switched off. */
    public static Wind wind(double speedMs, WindSettings settings) {
        return wind(speedMs, Double.NaN, settings);
    }

    /** The same, with where it blows from (API 1.8). */
    public static Wind wind(double speedMs, double fromDegrees, WindSettings settings) {
        if (settings == null || !settings.enabled() || !(speedMs > 0.0)) return Wind.CALM;
        return new Wind(speedMs, level(WindModel.Level.of(speedMs, settings.speeds())), fromDegrees);
    }

    public static Wind.Level level(WindModel.Level level) {
        return switch (level) {
            case CALM -> Wind.Level.CALM;
            case BREEZY -> Wind.Level.BREEZY;
            case WINDY -> Wind.Level.WINDY;
            case GALE -> Wind.Level.GALE;
        };
    }

    public static Wind.Day windDay(WindModel.Day day) {
        return new Wind.Day(day.day(), level(day.level()), day.meanMs(), day.fromDegrees());
    }

    /** A piece of equipment as the API shows it (API 1.2; its tier since 1.4). */
    public static EquipmentView equipment(EquipmentUnit unit) {
        ThermostatView.Mode mode = unit.running() && unit.operatingMode() != null
                ? mode(unit.operatingMode()) : ThermostatView.Mode.IDLE;
        return new EquipmentView(equipment(unit.type()), unit.system().key(), position(unit.position()),
                unit.enabled(), unit.running(), mode, unit.running() ? unit.motorRpm() : 0.0, unit.tier().number(),
                unit.inReach());
    }

    /** A vent; {@code water} when its system is a pool system. */
    public static VentView vent(ClimateVent vent, boolean water) {
        return new VentView(vent.system().key(), position(vent.position()),
                water ? VentView.Medium.WATER : VentView.Medium.AIR);
    }

    public static InstrumentView thermometer(Thermometer thermometer) {
        InstrumentView.Kind kind = switch (thermometer.reads()) {
            case TEMPERATURE -> InstrumentView.Kind.THERMOMETER;
            case HUMIDITY -> InstrumentView.Kind.HYGROMETER;
            case BOTH -> InstrumentView.Kind.THERMO_HYGROMETER;
            case AIR -> InstrumentView.Kind.AIR_MONITOR;
        };
        return new InstrumentView(kind, thermometer.label(), position(thermometer.position()), Optional.empty(),
                List.of());
    }

    public static InstrumentView sensor(Sensor sensor) {
        InstrumentView.Kind kind = switch (sensor.reads()) {
            case TEMPERATURE -> InstrumentView.Kind.TEMPERATURE_SENSOR;
            case HUMIDITY -> InstrumentView.Kind.HUMIDITY_SENSOR;
            case BOTH -> InstrumentView.Kind.TEMPERATURE_HUMIDITY_SENSOR;
            case WEATHER -> InstrumentView.Kind.WEATHER_SENSOR;
            case AIR -> InstrumentView.Kind.AIR_SENSOR;
            case WIND -> InstrumentView.Kind.WIND_SENSOR;
        };
        return new InstrumentView(kind, sensor.label(), position(sensor.position()), Optional.empty(), List.of());
    }

    public static InstrumentView sensorHub(SensorHub hub) {
        return new InstrumentView(InstrumentView.Kind.SENSOR_HUB, hub.label(), position(hub.position()),
                Optional.empty(), hub.sensors().stream().map(ApiViews::position).toList());
    }

    /** A monitor links the equipment of its system (1.3); an unlinked one has no system. */
    public static InstrumentView rpmMonitor(RpmMonitor monitor, List<EquipmentUnit> shown) {
        return new InstrumentView(InstrumentView.Kind.RPM_MONITOR, monitor.label(), position(monitor.position()),
                key(monitor.system()), shown.stream().map(unit -> position(unit.position())).toList());
    }

    public static InstrumentView settingsPanel(SettingsPanel panel) {
        return new InstrumentView(InstrumentView.Kind.SETTINGS_PANEL, panel.label(), position(panel.position()),
                key(panel.system()), List.of());
    }

    private static Optional<String> key(SystemId system) {
        return system == null ? Optional.empty() : Optional.of(system.key());
    }
}
