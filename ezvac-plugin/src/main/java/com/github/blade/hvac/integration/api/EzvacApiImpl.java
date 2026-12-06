package com.github.blade.hvac.integration.api;

import com.github.blade.hvac.api.AirQuality;
import com.github.blade.hvac.api.Wind;
import com.github.blade.hvac.simulation.AirQualityModel;
import com.github.blade.hvac.simulation.WindModel;
import com.github.blade.hvac.config.WindSettings;
import com.github.blade.hvac.service.WindService;
import com.github.blade.hvac.simulation.SizingModel;
import com.github.blade.hvac.service.WeatherStationService;
import com.github.blade.hvac.model.OperatingMode;
import com.github.blade.hvac.model.DeviceKind;
import com.github.blade.hvac.config.ServerSwitches;
import com.github.blade.hvac.api.WeatherStationView;
import com.github.blade.hvac.api.ServerSettingsView;
import com.github.blade.hvac.api.SystemSize;
import com.github.blade.hvac.api.ClimateReading;
import com.github.blade.hvac.api.ClimateUnitView;
import com.github.blade.hvac.api.EquipmentView;
import com.github.blade.hvac.api.EzvacApi;
import com.github.blade.hvac.api.EzvacLinkTool;
import com.github.blade.hvac.api.HvacDevice;
import com.github.blade.hvac.api.InstrumentView;
import com.github.blade.hvac.api.OutdoorClimate;
import com.github.blade.hvac.api.Position;
import com.github.blade.hvac.api.SeasonView;
import com.github.blade.hvac.api.TemperatureUnit;
import com.github.blade.hvac.api.ThermostatView;
import com.github.blade.hvac.api.VentView;
import com.github.blade.hvac.api.event.DeviceRemovedEvent;
import com.github.blade.hvac.api.event.PlayerClimateUpdateEvent;
import com.github.blade.hvac.api.hud.EzvacHud;
import com.github.blade.hvac.command.LinkTool;
import com.github.blade.hvac.config.AirQualitySettings;
import com.github.blade.hvac.config.HvacSettings;
import com.github.blade.hvac.hud.ClimateHudService;
import com.github.blade.hvac.model.BlockKey;
import com.github.blade.hvac.model.ClimateUnit;
import com.github.blade.hvac.model.ClimateVent;
import com.github.blade.hvac.model.WeatherStation;
import com.github.blade.hvac.model.EquipmentUnit;
import com.github.blade.hvac.model.RpmMonitor;
import com.github.blade.hvac.model.Sensor;
import com.github.blade.hvac.model.SensorHub;
import com.github.blade.hvac.model.SettingsPanel;
import com.github.blade.hvac.model.SystemId;
import com.github.blade.hvac.model.Thermometer;
import com.github.blade.hvac.model.Thermostat;
import com.github.blade.hvac.service.AirflowService;
import com.github.blade.hvac.service.HvacController;
import com.github.blade.hvac.service.HvacRegistry;
import com.github.blade.hvac.service.OutdoorTemperatureService;
import com.github.blade.hvac.service.SeasonService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * EZvac's public API, read-only (and addon HUD sections since 1.1, every device since 1.2): it adapts what EZvac already
 * works out for the HUD, signs and commands, and hands out immutable views.
 * Registered with Paper's services manager while EZvac is enabled.
 */
public final class EzvacApiImpl implements EzvacApi, Listener, ClimateHudService.ReadingObserver,
        HvacRegistry.DeviceObserver {
    private final String pluginVersion;
    private final HvacSettings settings;
    private final HvacRegistry registry;
    private final HvacController controller;
    private final AirflowService airflow;
    private final OutdoorTemperatureService outdoor;
    private final SeasonService seasons;
    private final HudSections hud;
    private EzvacLinkTool linkTool;
    /** The last update per player, for latestFor from any thread. */
    private final Map<UUID, ClimateReading> latest = new ConcurrentHashMap<>();

    public EzvacApiImpl(String pluginVersion, HvacSettings settings, HvacRegistry registry, HvacController controller,
                        AirflowService airflow, OutdoorTemperatureService outdoor, SeasonService seasons,
                        ClimateHudService hudService, Logger logger) {
        this.pluginVersion = Objects.requireNonNull(pluginVersion, "pluginVersion");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.controller = Objects.requireNonNull(controller, "controller");
        this.airflow = Objects.requireNonNull(airflow, "airflow");
        this.outdoor = Objects.requireNonNull(outdoor, "outdoor");
        this.seasons = Objects.requireNonNull(seasons, "seasons");
        this.hud = new HudSections(logger, hudService.format(), (player, reading) ->
                ApiViews.reading(Position.of(player.getLocation()), reading, seasonOf(player.getWorld()), air(),
                        wind()));
        outdoor.setWeatherShown(this::showsWeather);
    }

    /** The addon sections, for the HUD to draw. */
    public HudSections sections() { return hud; }

    /** Set once the command, which owns the link tool, exists. */
    public void setLinkTool(LinkTool tool) {
        this.linkTool = new ApiLinkTool(tool, registry);
        tool.setGate(this::linkGate);
    }

    /** Every click with the link tool asks plugins first (API 1.14): DeviceLinkEvent's result decides. */
    private org.bukkit.event.Event.Result linkGate(Player player, org.bukkit.inventory.ItemStack tool,
                                                   com.github.blade.hvac.api.event.DeviceLinkEvent.Action action,
                                                   org.bukkit.block.Block block, boolean sneaking) {
        BlockKey key = BlockKey.of(block.getLocation());
        var event = new com.github.blade.hvac.api.event.DeviceLinkEvent(player, tool, action, ApiViews.position(key),
                block.getType(), linkTarget(key), linkTool.selection(tool), sneaking);
        Bukkit.getPluginManager().callEvent(event);
        return event.getResult();
    }

    // ---- building for players (API 1.14) ----

    private com.github.blade.hvac.command.HvacCommand builder;
    /** The devices added while a build call runs; null otherwise. */
    private List<Object> building;

    /** Set once the command exists: building for players runs its create code. */
    public void setBuilder(com.github.blade.hvac.command.HvacCommand command) { this.builder = command; }

    @Override
    public com.github.blade.hvac.api.build.EzvacBuild build(org.bukkit.plugin.Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        return new com.github.blade.hvac.api.build.EzvacBuild() {
            @Override
            public org.bukkit.plugin.Plugin plugin() { return plugin; }

            @Override
            public com.github.blade.hvac.api.build.BuildResult create(Player player, List<String> args) {
                return buildFor(player, args);
            }
        };
    }

    private com.github.blade.hvac.api.build.BuildResult buildFor(Player player, List<String> args) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(args, "args");
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Build on the server's main thread");
        if (builder == null) throw new IllegalStateException("EZvac hasn't finished starting");
        org.bukkit.block.Block block = player.getTargetBlockExact(6);
        Position position = block == null ? null : ApiViews.position(BlockKey.of(block.getLocation()));
        List<Object> made = new ArrayList<>();
        List<Object> outer = building;
        building = made;
        try {
            builder.createForAddon(player, List.copyOf(args));
        } catch (IllegalArgumentException refused) {
            return com.github.blade.hvac.api.build.BuildResult.refused(position,
                    com.github.blade.hvac.lang.UserError.describe(refused));
        } finally {
            building = outer;
        }
        Optional<HvacDevice> device = made.stream().filter(EzvacApiImpl::inApi).findFirst().map(this::device);
        return new com.github.blade.hvac.api.build.BuildResult(true, device, Optional.ofNullable(position),
                Optional.empty());
    }

    private WeatherStationService stations;
    private ServerSwitches switches;

    /** BETA 1.0's weather stations and quick settings, for API 1.6; set once both exist. */
    public void setBeta(WeatherStationService stations, ServerSwitches switches) {
        this.stations = stations;
        this.switches = switches;
    }

    // ---- API 1.6 (EZvac BETA 1.0) ----

    @Override
    public Optional<SystemSize> systemSize(World world, String system) {
        if (world == null || system == null) return Optional.empty();
        SystemId id;
        try {
            id = new SystemId(world.getUID(), system);
        } catch (IllegalArgumentException notAKey) {
            return Optional.empty();
        }
        SizingModel.Assessment cooling = controller.assess(id, OperatingMode.COOLING);
        SizingModel.Assessment heating = controller.assess(id, OperatingMode.HEATING);
        if (cooling == null || heating == null) return Optional.empty();
        AirflowService.Shape shape = airflow.shape(id);
        return Optional.of(ApiViews.systemSize(id, cooling, heating, shape == null ? Map.of() : shape.contacts()));
    }

    @Override
    public Optional<com.github.blade.hvac.api.SystemSpace> systemSpace(World world, String system) {
        if (world == null || system == null) return Optional.empty();
        SystemId id;
        try {
            id = new SystemId(world.getUID(), system);
        } catch (IllegalArgumentException notAKey) {
            return Optional.empty();
        }
        AirflowService.Space space = airflow.space(id);
        if (space == null) return Optional.empty();
        return Optional.of(new com.github.blade.hvac.api.SystemSpace(system, positions(world, space.edge()),
                positions(world, space.openings()), space.water(), space.capped()));
    }

    private static java.util.List<com.github.blade.hvac.api.Position> positions(World world, long[] cells) {
        java.util.List<com.github.blade.hvac.api.Position> out = new java.util.ArrayList<>(cells.length);
        for (long cell : cells)
            out.add(new com.github.blade.hvac.api.Position(world.getUID(), AirflowService.unpackX(cell),
                    AirflowService.unpackY(cell), AirflowService.unpackZ(cell)));
        return out;
    }

    @Override
    public ServerSettingsView serverSettings() {
        if (switches == null) return EzvacApi.super.serverSettings();
        java.util.Set<String> off = new java.util.TreeSet<>();
        for (DeviceKind kind : DeviceKind.values()) if (switches.isOff(kind)) off.add(kind.configName());
        return new ServerSettingsView(off, switches.airQuality(), switches.pollen(), switches.wind(),
                switches.seasons(), switches.sizing());
    }

    @Override
    public Collection<WeatherStationView> weatherStations(World world) {
        if (world == null || stations == null) return List.of();
        List<WeatherStationView> out = new ArrayList<>();
        for (WeatherStation station : registry.weatherStations())
            if (station.position().worldId().equals(world.getUID())) out.add(stationView(station));
        out.sort(java.util.Comparator.comparing((WeatherStationView view) -> view.position().x())
                .thenComparing(view -> view.position().z()).thenComparing(view -> view.position().y()));
        return List.copyOf(out);
    }

    @Override
    public Optional<WeatherStationView> weatherStationAt(Position position) {
        if (position == null || stations == null) return Optional.empty();
        WeatherStation station = registry.weatherStationAt(new BlockKey(position.world(), position.x(), position.y(),
                position.z()));
        return station == null ? Optional.empty() : Optional.of(stationView(station));
    }

    @Override
    public List<WeatherStationView> weatherStationsNear(Location location) {
        if (location == null || stations == null) return List.of();
        return stations.nearby(location, Integer.MAX_VALUE).stream().map(this::stationView).toList();
    }

    private WeatherStationView stationView(WeatherStation station) {
        boolean working = WeatherStationService.working(station);
        WindModel.Spot windNow = working ? stations.windNow(station) : null;
        AirQualityModel.Air airNow = working ? stations.airNow(station) : null;
        return ApiViews.weatherStation(station, stations.nowF(station),
                working ? stations.forecast(station) : List.of(),
                stations.settings().areaRadius(), stations.settings().areaHeight(),
                windNow == null ? Wind.CALM : ApiViews.wind(windNow.speedMs(), windNow.fromDegrees(), wind()),
                airNow == null ? Optional.empty() : ApiViews.airQuality(airNow, air()));
    }

    @Override
    public EzvacLinkTool linkTool() {
        if (linkTool == null) throw new IllegalStateException("EZvac is still starting");
        return linkTool;
    }

    @Override
    public EzvacHud hud() { return hud; }

    @Override
    public String apiVersion() { return API_VERSION; }

    @Override
    public String pluginVersion() { return pluginVersion; }

    @Override
    public TemperatureUnit units() {
        return settings.units() == com.github.blade.hvac.config.TemperatureUnit.C ? TemperatureUnit.C : TemperatureUnit.F;
    }

    @Override
    public ClimateReading readingAt(Location location) {
        return ApiViews.reading(Position.of(location), airflow.temperatureAt(location), seasonOf(location.getWorld()),
                air(), wind());
    }

    @Override
    public ClimateReading readingFor(Player player) {
        return ApiViews.reading(Position.of(player.getLocation()),
                airflow.temperatureForBody(player.getLocation(), player.getEyeLocation()), seasonOf(player.getWorld()),
                air(), wind());
    }

    @Override
    public Optional<ClimateReading> latestFor(UUID player) {
        return Optional.ofNullable(latest.get(player));
    }

    @Override
    public OutdoorClimate outdoorAt(Location location) {
        OutdoorTemperatureService.Outdoor out = outdoor.climateAt(location);
        return new OutdoorClimate(out.airF(), out.waterF(), out.humidity(), out.dewPointF(), out.feelsLikeF(),
                out.weather(), outdoor.seasonShiftAt(location),
                ApiViews.wind(out.windMs(), out.windFromDegrees(), wind()));
    }

    @Override
    public Collection<ThermostatView> thermostats() {
        return registry.thermostats().stream().map(this::view).toList();
    }

    @Override
    @Deprecated(since = "1.3")
    public Optional<ThermostatView> thermostat(World world, String id) {
        if (world == null || id == null) return Optional.empty();
        return registry.thermostatsLabelled(world.getUID(), id).stream().findFirst().map(this::view);
    }

    @Override
    public Optional<ThermostatView> thermostatAt(Position position) {
        if (position == null) return Optional.empty();
        Thermostat thermostat = registry.thermostatAt(new BlockKey(position.world(), position.x(), position.y(),
                position.z()));
        return thermostat == null ? Optional.empty() : Optional.of(view(thermostat));
    }

    @Override
    public Optional<ThermostatView> thermostatOf(World world, String system) {
        if (world == null || system == null) return Optional.empty();
        try {
            Thermostat thermostat = registry.thermostatFor(new SystemId(world.getUID(), system));
            return thermostat == null ? Optional.empty() : Optional.of(view(thermostat));
        } catch (IllegalArgumentException notAKey) {
            return Optional.empty();
        }
    }

    @Override
    public Collection<ClimateUnitView> climateUnits() {
        return registry.climateUnits().stream().map(ApiViews::climateUnit).toList();
    }

    @Override
    public Collection<ThermostatView> thermostats(World world) {
        UUID id = worldId(world);
        return registry.thermostats().stream().filter(device -> device.position().worldId().equals(id))
                .map(this::view).toList();
    }

    @Override
    public Collection<ClimateUnitView> climateUnits(World world) {
        UUID id = worldId(world);
        return registry.climateUnits().stream().filter(device -> device.position().worldId().equals(id))
                .map(ApiViews::climateUnit).toList();
    }

    @Override
    public Collection<EquipmentView> equipment() {
        return registry.equipment().stream().map(ApiViews::equipment).toList();
    }

    @Override
    public Collection<EquipmentView> equipment(World world) {
        UUID id = worldId(world);
        return registry.equipment().stream().filter(device -> device.position().worldId().equals(id))
                .map(ApiViews::equipment).toList();
    }

    @Override
    public Collection<VentView> vents() {
        return registry.vents().stream().map(this::vent).toList();
    }

    @Override
    public Collection<VentView> vents(World world) {
        UUID id = worldId(world);
        return registry.vents().stream().filter(device -> device.position().worldId().equals(id))
                .map(this::vent).toList();
    }

    @Override
    public Collection<InstrumentView> instruments() {
        return instrumentsIn(null);
    }

    @Override
    public Collection<InstrumentView> instruments(World world) {
        return instrumentsIn(worldId(world));
    }

    /** Thermometers, sensors, hubs, RPM monitors and panels in a world, or everywhere for null. */
    private List<InstrumentView> instrumentsIn(UUID world) {
        List<InstrumentView> out = new ArrayList<>();
        for (Thermometer device : registry.thermometers())
            if (in(world, device.position())) out.add(ApiViews.thermometer(device));
        for (Sensor device : registry.sensors())
            if (in(world, device.position())) out.add(ApiViews.sensor(device));
        for (SensorHub device : registry.sensorHubs())
            if (in(world, device.position())) out.add(ApiViews.sensorHub(device));
        for (RpmMonitor device : registry.rpmMonitors())
            if (in(world, device.position())) out.add(rpmMonitor(device));
        for (SettingsPanel device : registry.settingsPanels())
            if (in(world, device.position())) out.add(ApiViews.settingsPanel(device));
        return List.copyOf(out);
    }

    @Override
    public Collection<HvacDevice> devices(World world) {
        List<HvacDevice> out = new ArrayList<>();
        out.addAll(thermostats(world));
        out.addAll(equipment(world));
        out.addAll(vents(world));
        out.addAll(climateUnits(world));
        out.addAll(instruments(world));
        return List.copyOf(out);
    }

    private static UUID worldId(World world) {
        return Objects.requireNonNull(world, "world").getUID();
    }

    private static boolean in(UUID world, BlockKey position) {
        return world == null || position.worldId().equals(world);
    }

    /** A vent blows water when its system is a pool system: a pool thermostat, or water-loop equipment. */
    private VentView vent(ClimateVent vent) {
        return ApiViews.vent(vent, poolSystem(vent.system()));
    }

    private boolean poolSystem(SystemId system) {
        Thermostat thermostat = registry.thermostatFor(system);
        if (thermostat != null) return thermostat.pool();
        return registry.equipmentFor(system).stream().anyMatch(unit -> unit.type().waterLoop());
    }

    private InstrumentView rpmMonitor(RpmMonitor monitor) {
        return ApiViews.rpmMonitor(monitor, monitor.system() == null ? List.of() : registry.equipmentFor(monitor.system()));
    }

    /** Any of EZvac's devices as the API shows it. */
    HvacDevice device(Object device) {
        return switch (device) {
            case Thermostat thermostat -> view(thermostat);
            case EquipmentUnit unit -> ApiViews.equipment(unit);
            case ClimateVent vent -> vent(vent);
            case ClimateUnit unit -> ApiViews.climateUnit(unit, air());
            case Thermometer thermometer -> ApiViews.thermometer(thermometer);
            case Sensor sensor -> ApiViews.sensor(sensor);
            case SensorHub hub -> ApiViews.sensorHub(hub);
            case RpmMonitor monitor -> rpmMonitor(monitor);
            case SettingsPanel panel -> ApiViews.settingsPanel(panel);
            default -> throw new IllegalArgumentException("not an EZvac device: " + device);
        };
    }

    // ---- devices added and removed (API 1.2) ----

    /**
     * Weather stations (BETA 1.0) aren't part of API 1.5, which addons were
     * built against: they're never reported, rather than reported as
     * something they aren't.
     */
    static boolean inApi(Object device) {
        return !(device instanceof WeatherStation);
    }

    @Override
    public void added(Object device) {
        if (building != null) building.add(device);
        if (!inApi(device)) return;
        ApiEvents.deviceAdded(() -> device(device));
    }

    @Override
    public void removed(Object device, HvacRegistry.DeviceObserver.Cause cause) {
        if (!inApi(device)) return;
        ApiEvents.deviceRemoved(() -> device(device), switch (cause) {
            case BROKEN -> DeviceRemovedEvent.Cause.BROKEN;
            case COMMAND -> DeviceRemovedEvent.Cause.COMMAND;
            case MISSING -> DeviceRemovedEvent.Cause.MISSING;
        });
    }

    @Override
    public Optional<SeasonView> season(World world) {
        if (world == null) return Optional.empty();
        UUID id = world.getUID();
        if (!seasons.settings().enabled() || !seasons.tracks(id)) return Optional.empty();
        return Optional.of(new SeasonView(ApiViews.season(seasons.season(id)), seasons.dayOfSeason(id),
                seasons.settings().daysPerSeason(), seasons.paused(id)));
    }

    @Override
    public List<Wind.Day> windForecast(World world, int days) {
        WindService wind = outdoor.wind();
        if (world == null || days < 1 || wind == null || !wind.enabled() || !WindService.hasWind(world))
            return List.of();
        return wind.forecast(world, Math.min(days, 30)).stream().map(ApiViews::windDay).toList();
    }

    @Override
    public List<Wind.Day> windForecast(Location location, int days) {
        WindService wind = outdoor.wind();
        World world = location == null ? null : location.getWorld();
        if (world == null || days < 1 || wind == null || !wind.enabled() || !WindService.hasWind(world))
            return List.of();
        return wind.forecastAt(world, location.getX(), location.getZ(), Math.min(days, 30)).stream()
                .map(ApiViews::windDay).toList();
    }

    @Override
    public Wind windAt(World world, int x, int z) {
        WindService wind = outdoor.wind();
        if (world == null || wind == null || !wind.enabled() || !WindService.hasWind(world)) return Wind.CALM;
        WindModel.Spot spot = wind.at(world, x + 0.5, z + 0.5);
        return ApiViews.wind(spot.speedMs(), spot.fromDegrees(), wind());
    }

    @Override
    public Optional<AirQuality> outdoorAirAt(World world, int x, int z) {
        AirQualityModel.Air open = outdoor.openAirAt(world, x + 0.5, z + 0.5);
        return open == null ? Optional.empty() : ApiViews.airQuality(open, air());
    }

    @Override
    public com.github.blade.hvac.api.Precipitation precipitationAt(World world, int x, int y, int z) {
        return switch (outdoor.fallingAt(world, x, y, z)) {
            case NONE -> com.github.blade.hvac.api.Precipitation.NONE;
            case RAIN -> com.github.blade.hvac.api.Precipitation.RAIN;
            case SNOW -> com.github.blade.hvac.api.Precipitation.SNOW;
        };
    }

    @Override
    public double snowLineAt(World world, int x, int z) {
        return outdoor.snowLineAt(world, x, z);
    }

    @Override
    public double freezingWaterF(World world, int x, int y, int z) {
        return outdoor.naturalWaterUnheldAt(world, x, y, z);
    }

    @Override
    public double dailyMeanAirF(World world, int x, int y, int z) {
        return outdoor.dailyMeanAt(world, x, y, z);
    }

    @Override
    public void setWeatherPlan(org.bukkit.plugin.Plugin plugin, com.github.blade.hvac.api.WeatherPlan plan) {
        java.util.Objects.requireNonNull(plugin, "plugin");
        outdoor.plannedWeather().set(plugin, plan);
    }

    private com.github.blade.hvac.addons.AddonService addons;

    /** The Addons menu's service, once it is set up: addons register after EZvac has started. */
    public void setAddons(com.github.blade.hvac.addons.AddonService addons) { this.addons = addons; }

    @Override
    public com.github.blade.hvac.api.addon.AddonSwitches registerAddon(org.bukkit.plugin.Plugin plugin,
                                                                       com.github.blade.hvac.api.addon.Addon addon) {
        java.util.Objects.requireNonNull(plugin, "plugin");
        java.util.Objects.requireNonNull(addon, "addon");
        return addons == null ? com.github.blade.hvac.api.addon.AddonSwitches.ALL_ON : addons.register(plugin, addon);
    }

    @Override
    public Optional<com.github.blade.hvac.api.WeatherPlan> weatherPlan() {
        return outdoor.plannedWeather().plan();
    }

    /** A plugin's weather plan goes with it (API 1.9). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlanOwnerDisable(org.bukkit.event.server.PluginDisableEvent event) {
        outdoor.plannedWeather().dropFrom(event.getPlugin());
        weatherShownBy.remove(event.getPlugin().getName());
    }

    // ---- API 1.12 ----

    @Override
    public double storageTemperatureF(World world, int x, int y, int z) {
        if (world == null || !world.isChunkLoaded(x >> 4, z >> 4)) return Double.NaN;
        BlockKey key = BlockKey.of(new Location(world, x, y, z));
        com.github.blade.hvac.model.Refrigerator refrigerator = registry.refrigeratorAt(key);
        if (refrigerator != null && refrigerator.keepsCold(key) && Double.isFinite(refrigerator.insideAt(key)))
            return refrigerator.insideAt(key);
        return readingAt(new Location(world, x + 0.5, y + 0.5, z + 0.5)).temperatureF();
    }

    @Override
    public double storageTemperatureF(World world, int x, int y, int z, int slot) {
        if (world == null || !world.isChunkLoaded(x >> 4, z >> 4)) return Double.NaN;
        BlockKey key = BlockKey.of(new Location(world, x, y, z));
        com.github.blade.hvac.model.Refrigerator refrigerator = registry.refrigeratorAt(key);
        if (refrigerator != null && refrigerator.keepsCold(key) && Double.isFinite(refrigerator.insideAt(key, slot)))
            return refrigerator.insideAt(key, slot);
        return storageTemperatureF(world, x, y, z);
    }

    // ---- API 1.11 ----

    /** Plugins showing EZvac's rain and snow, by name: in which worlds. */
    private final Map<String, java.util.function.Predicate<World>> weatherShownBy = new java.util.LinkedHashMap<>();

    @Override
    public void setShowsWeather(org.bukkit.plugin.Plugin plugin, java.util.function.Predicate<World> worlds) {
        Objects.requireNonNull(plugin, "plugin");
        if (worlds == null) weatherShownBy.remove(plugin.getName());
        else weatherShownBy.put(plugin.getName(), worlds);
    }

    /** The EZclimates that came before API 1.11, which shows EZvac's weather without saying so. */
    static final String EZCLIMATES = "EZclimates";

    /**
     * Whether players in a world see EZvac's own rain and snow: a plugin
     * said so (API 1.11), or EZclimates 0.1.0, which can't, runs with its
     * seasonal looks on, in an overworld (where it shows them).
     */
    boolean showsWeather(World world) {
        for (Map.Entry<String, java.util.function.Predicate<World>> shower : weatherShownBy.entrySet()) {
            org.bukkit.plugin.Plugin there = org.bukkit.Bukkit.getPluginManager().getPlugin(shower.getKey());
            if (there != null && there.isEnabled() && shower.getValue().test(world)) return true;
        }
        if (weatherShownBy.containsKey(EZCLIMATES) || addons == null || !addons.runs(EZCLIMATES)) return false;
        return addons.partOn(EZCLIMATES, "looks") && world.getEnvironment() == World.Environment.NORMAL;
    }

    private Optional<SeasonView.Season> seasonOf(World world) {
        return season(world).map(SeasonView::season);
    }

    // ---- API 1.12: control ----

    /** The changes plugins make (and screen buttons), once EZvac has started. */
    private volatile DeviceControls controls;
    private org.bukkit.plugin.Plugin ezvac;
    /** Control calls from other threads still waiting for the main thread. */
    private final java.util.Set<java.util.concurrent.CompletableFuture<?>> waiting = ControlImpl.waitingSet();

    public void setControls(DeviceControls controls, org.bukkit.plugin.Plugin ezvac) {
        this.controls = controls;
        this.ezvac = ezvac;
    }

    /** EZvac stopping: calls still waiting complete now. */
    public void stopControls() {
        ControlImpl.stopping(waiting);
    }

    @Override
    public com.github.blade.hvac.api.control.EzvacControl control(org.bukkit.plugin.Plugin plugin) {
        if (ezvac == null) throw new IllegalStateException("EZvac hasn't finished starting");
        return new ControlImpl(ezvac, plugin, Optional.empty(), () -> controls, waiting);
    }

    /** The device at a block (any of its blocks), as the API shows it: what a control call answers with. */
    public Optional<HvacDevice> deviceView(BlockKey key) {
        Thermostat thermostat = registry.thermostatAt(key);
        if (thermostat != null) return Optional.of(view(thermostat));
        com.github.blade.hvac.model.ClimateUnit unit = registry.climateUnitAt(key);
        if (unit != null) return Optional.of(ApiViews.climateUnit(unit, air()));
        com.github.blade.hvac.model.EquipmentUnit equipment = registry.equipmentAt(key);
        if (equipment != null) return Optional.of(ApiViews.equipment(equipment));
        com.github.blade.hvac.model.SettingsPanel panel = registry.settingsPanelAt(key);
        if (panel != null && panel.system() != null) {
            Thermostat head = registry.thermostatFor(panel.system());
            if (head != null) return Optional.of(view(head));
        }
        return Optional.empty();
    }

    @Override
    public Optional<HvacDevice> deviceAt(Position position) {
        Objects.requireNonNull(position, "position");
        return linkTarget(new BlockKey(position.world(), position.x(), position.y(), position.z()));
    }

    /** The device a link tool click lands on, whatever it is: a vent, a sensor or a settings panel too. */
    private Optional<HvacDevice> linkTarget(BlockKey key) {
        Object device = registry.thermostatAt(key);
        if (device == null) device = registry.equipmentAt(key);
        if (device == null) device = registry.ventAt(key);
        if (device == null) device = registry.settingsPanelAt(key);
        if (device == null) device = registry.rpmMonitorAt(key);
        if (device == null) device = registry.sensorHubAt(key);
        if (device == null) device = registry.sensorAt(key);
        if (device == null) device = registry.climateUnitAt(key);
        if (device == null) device = registry.thermometerAt(key);
        return device == null ? Optional.empty() : Optional.of(device(device));
    }

    private ThermostatView view(Thermostat thermostat) {
        return ApiViews.thermostat(thermostat, controller.status(thermostat.system()), air(),
                registry.profileFor(thermostat.system()));
    }

    // ---- per-player updates, on the HUD's cadence ----

    @Override
    public boolean wanted() {
        return ApiEvents.listened(PlayerClimateUpdateEvent.getHandlerList());
    }

    @Override
    public void observe(Player player, AirflowService.TemperatureReading reading) {
        ClimateReading current = ApiViews.reading(Position.of(player.getLocation()), reading,
                seasonOf(player.getWorld()), air(), wind());
        ClimateReading previous = latest.put(player.getUniqueId(), current);
        Bukkit.getPluginManager().callEvent(new PlayerClimateUpdateEvent(player, previous, current));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        latest.remove(event.getPlayer().getUniqueId());
    }

    /** Forgets every player, when EZvac stops. */
    public void clear() {
        latest.clear();
        hud.clear();
    }

    /** The server's wind settings, so readings carry the wind when it is on (API 1.5). */
    private WindSettings wind() {
        return outdoor.climate().wind();
    }

    /** The server's air quality settings, so views carry the air when it is on (API 1.5). */
    private AirQualitySettings air() {
        return outdoor.climate().airQuality();
    }
}
