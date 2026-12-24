package com.github.blade.hvac;

import com.github.blade.hvac.command.HvacCommand;
import com.github.blade.hvac.config.ClimateSettings;
import com.github.blade.hvac.config.ConfigUpdater;
import com.github.blade.hvac.config.HudSettings;
import com.github.blade.hvac.config.HvacSettings;
import com.github.blade.hvac.config.SoundSettings;
import com.github.blade.hvac.api.EzvacApi;
import com.github.blade.hvac.gui.ControlMenus;
import com.github.blade.hvac.integration.api.ApiEvents;
import com.github.blade.hvac.integration.api.ApiViews;
import com.github.blade.hvac.integration.api.EzvacApiImpl;
import com.github.blade.hvac.model.EquipmentUnit;
import com.github.blade.hvac.hud.ClimateHudService;
import com.github.blade.hvac.integration.placeholderapi.PlaceholderApiBridge;
import com.github.blade.hvac.listener.HvacListener;
import com.github.blade.hvac.service.*;
import com.github.blade.hvac.update.UpdateNotifier;
import com.github.blade.hvac.config.ServerSwitches;
import com.github.blade.hvac.config.SizingSettings;
import com.github.blade.hvac.gui.QuickSettingsMenu;
import com.github.blade.hvac.gui.ForecastMenu;
import com.github.blade.hvac.config.WeatherStationSettings;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;

/** Standalone EZvac bootstrap and lifecycle owner. */
public final class HvacPlugin extends JavaPlugin {
    private HvacSettings settings;
    private ClimateSettings climate;
    private WeatherService weather;
    private SeasonService seasons;
    private com.github.blade.hvac.addons.AddonService addons;
    private com.github.blade.hvac.debug.EzDebug ezdebug;

    /** EZvac's built-in EZdebug (BETA 1.0 Pilot 5). */
    public com.github.blade.hvac.debug.EzDebug ezdebug() { return ezdebug; }
    private HvacRegistry registry;
    private OutdoorTemperatureService outdoor;
    private AirflowService airflow;
    private DisplayService displays;
    private HvacController controller;
    private HvacAudioService audio;
    private ClimateUnitService units;
    private ControlMenus menus;
    private EzvacApiImpl api;
    /** Units running after the last cycle, for the humidifier bubbles between cycles. */
    private List<com.github.blade.hvac.model.ClimateUnit> runningUnits = List.of();
    private BukkitTask bubbleTask;
    /** Turns the new look's icons (BETA 1.0 Pilot 7). */
    private BukkitTask panelTask;
    /** Changes to devices from plugins and screen buttons (BETA 1.0 Pilot 7). */
    private com.github.blade.hvac.integration.api.DeviceControls controls;

    public com.github.blade.hvac.integration.api.DeviceControls controls() { return controls; }
    private ClimateHudService hud;
    private UpdateNotifier updates;
    private ServerSwitches switches;
    private RegistryBackups backups;
    private QuickSettingsMenu quickSettings;
    private WeatherStationService weatherStations;
    private ForecastMenu forecastMenu;
    private BukkitTask stationTask;
    private BukkitTask smokeTask;
    private OutdoorSmokeService outdoorSmoke;
    private BukkitTask sparkTask;
    /** Unregisters %ezvac_*%; null unless PlaceholderAPI is installed. */
    private Runnable placeholderUnregister;
    private AirQualityService airQuality;
    private BukkitTask controllerTask;
    private BukkitTask airflowTask;
    private boolean immediateSyncQueued;
    private long ticksSinceDisplay;
    private long ticksSinceSave;

    @Override
    public void onEnable() {
        try {
            // A new install (BETA 1.0 Pilot 10): no config.yml yet, so an admin is asked to set EZvac up.
            boolean fresh = !new File(getDataFolder(), "config.yml").isFile();
            saveDefaultConfig();
            addNewSettingsToConfig();
            // The words players see, in the server's language (BETA 1.1).
            com.github.blade.hvac.lang.Lang.load(getConfig().getString("language", "en"), getDataFolder(),
                    getLogger()::warning);
            if (fresh) {
                getConfig().set("setup.done", false);
                saveConfig();
                getLogger().info("EZvac is newly installed: an admin will be asked to set it up when they join"
                        + " (/hvac setup).");
            }
            // Installed first: every settings record answers its enabled() from them (BETA 1.0).
            switches = ServerSwitches.load(getConfig(), this::saveConfig, getLogger()::warning);
            switches.install();
            settings = HvacSettings.load(getConfig(), getLogger()::warning);
            climate = ClimateSettings.load(getConfig(), getLogger()::warning);
            registry = new HvacRegistry(this, settings);
            try {
                registry.load();
            } catch (RuntimeException failure) {
                // Stopped rather than disabled (BETA 1.0): nothing runs or saves, but admins are told why.
                stop(failure);
                return;
            }
            // Rain reaches dry areas by the world's season (BETA 1.0 Pilot 4); the seasons are set up below.
            weather = new WeatherService(climate.weather(), world -> climate.weather().dryRain().share(
                    seasons != null && climate.seasons().enabled() && seasons.tracks(world.getUID())
                            ? seasons.season(world.getUID()) : null));
            seasons = new SeasonService(getDataFolder(), climate.seasons(), getLogger()::warning);
            seasons.load(seasonDaysBefore > 0 ? seasonDaysBefore : climate.seasons().daysPerSeason());
            if (seasons.converted() > 0)
                getLogger().info("Seasons are now " + climate.seasons().daysPerSeason() + " days long: "
                        + seasons.converted() + " world(s) kept their season and day of season.");
            advanceSeasons();
            outdoor = new OutdoorTemperatureService(climate, weather, seasons,
                    new WindService(climate.wind(), seasons, new RegionClimate(climate, getLogger()::warning)));
            airflow = new AirflowService(registry, outdoor, settings);
            // Smoke from fires out in the open (BETA 1.0 Pilot 4): their sources are learned as chunks load.
            outdoorSmoke = new OutdoorSmokeService(climate.airQuality(), airflow::roomSmokeCells);
            outdoor.setSmoke(outdoorSmoke);
            // An addon's weather plan (API 1.9), once one registers; until then Minecraft's own weather.
            outdoor.setPlannedWeather(new PlannedWeather(getLogger()::warning));
            SizingSettings sizing = SizingSettings.load(getConfig(), getLogger()::warning);
            airflow.setSizing(sizing);
            displays = new DisplayService(this, registry, airflow, outdoor, settings,
                    screensOnly());
            weatherStations = new WeatherStationService(this, registry, outdoor, climate,
                    WeatherStationSettings.load(getConfig(), getLogger()::warning));
            weatherStations.setDisplays(displays);
            displays.setWeatherStations(weatherStations);
            airQuality = new AirQualityService(airflow, climate.airQuality());
            units = new ClimateUnitService(registry, airflow, outdoor, airQuality);
            units.setUnloadedDevices(settings.unloadedDevices());
            controller = new HvacController(this, registry, outdoor, airflow, settings, units);
            controller.setSizing(sizing);
            audio = new HvacAudioService(settings, loadSounds(), registry);
            hud = new ClimateHudService(this, airflow, HudSettings.load(getConfig()), seasons, climate.airQuality(),
                    climate.wind());

            HvacCommand commandHandler = new HvacCommand(this, registry, controller,
                    outdoor, airflow, displays, settings, hud, units);
            PluginCommand command = Objects.requireNonNull(getCommand("hvac"),
                    "Command 'hvac' is missing from plugin.yml");
            command.setExecutor(commandHandler);
            command.setTabCompleter(commandHandler);
            getServer().getPluginManager().registerEvents(new HvacListener(
                    this, registry, airflow, displays, commandHandler, units), this);
            getServer().getPluginManager().registerEvents(hud, this);
            frost = new com.github.blade.hvac.service.FreezerFrost(this, registry);
            getServer().getPluginManager().registerEvents(frost, this);
            frost.start();
            getServer().getPluginManager().registerEvents(
                    new com.github.blade.hvac.listener.RefrigeratorListener(registry, units, displays, frost), this);
            menus = new ControlMenus(this, registry, displays, settings, climate);
            // Every change to a device by a plugin (API 1.12) or a screen button goes through one place.
            controls = new com.github.blade.hvac.integration.api.DeviceControls(this, registry, displays, settings,
                    climate, key -> api == null ? java.util.Optional.empty() : api.deviceView(key));
            getServer().getPluginManager().registerEvents(new com.github.blade.hvac.gui.PanelControls(this, registry,
                    displays, settings, climate, displays.screens().panels(), controls), this);
            getServer().getPluginManager().registerEvents(menus, this);
            forecastMenu = new ForecastMenu(this, registry, weatherStations, displays, commandHandler::isTool);
            getServer().getPluginManager().registerEvents(forecastMenu, this);
            getServer().getPluginManager().registerEvents(weatherStations, this);
            registerApi();
            api.setLinkTool(commandHandler.linkTool());
            api.setBuilder(commandHandler);
            api.setBeta(weatherStations, switches);
            hud.setTiming(work -> tickCost.timed("HUD", work));
            hud.setShowToNewPlayers(getConfig().getBoolean("hud.show-to-new-players", false));
            hud.start();
            if (hud.sidebarYieldedTo() != null)
                getLogger().info(hud.sidebarYieldedTo() + " draws its own scoreboard, so the /hvac hud overlay uses"
                        + " the action bar instead of the sidebar. To show EZvac in that scoreboard, add"
                        + " %ezvac_temp%, %ezvac_bar% and friends to it (needs PlaceholderAPI).");
            if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) registerPlaceholders();
            else getLogger().info("PlaceholderAPI is not installed. The /hvac hud overlay works without it;"
                    + " install PlaceholderAPI to also show %ezvac_temp%, %ezvac_bar%, %ezvac_system% and"
                    + " more in scoreboard, TAB, and chat plugins.");

            controllerTask = getServer().getScheduler().runTaskTimer(this,
                    () -> runController(settings.controllerPeriodTicks()),
                    settings.controllerPeriodTicks(), settings.controllerPeriodTicks());
            airflowTask = getServer().getScheduler().runTaskTimer(this, tickCost.timed("Airflow", airflow::tick), 1L, 1L);
            // Weather stations measure at sunrise and sunset; the check is one comparison per world.
            stationTask = getServer().getScheduler().runTaskTimer(this,
                    tickCost.timed("Weather stations", weatherStations::tick), 40L, 40L);
            getServer().getPluginManager().registerEvents(outdoorSmoke, this);
            outdoorSmoke.start(getServer().getWorlds());
            smokeTask = getServer().getScheduler().runTaskTimer(this,
                    tickCost.timed("Open-air smoke", () -> outdoorSmoke.refresh(getServer().getWorlds())),
                    OutdoorSmokeService.REFRESH_TICKS, OutdoorSmokeService.REFRESH_TICKS);
            sparkTask = getServer().getScheduler().runTaskTimer(this, weatherStations::watch, 20L, 20L);
            long[] panelTicks = {0L};
            panelTask = getServer().getScheduler().runTaskTimer(this,
                    () -> displays.screens().panels().animate(panelTicks[0]++), 1L, 1L);
            bubbleTask = getServer().getScheduler().runTaskTimer(this,
                    () -> { audio.bubble(runningUnits); audio.ventBubbles(registry); }, HvacAudioService.BUBBLE_PERIOD_TICKS,
                    HvacAudioService.BUBBLE_PERIOD_TICKS);
            displays.refreshAll(true);
            requestImmediateSync();
            String legacy = legacyServerWarning(getServer().getMinecraftVersion());
            if (legacy != null) getLogger().warning(legacy);
            updates = new UpdateNotifier(this, getPluginMeta().getVersion(), getServer().getMinecraftVersion(),
                    getConfig().getBoolean("updates.notify-admins", true));
            updates.setChannel(getConfig().getString("updates.channel", "auto"));
            getServer().getPluginManager().registerEvents(updates, this);
            if (getConfig().getBoolean("updates.check", true)) updates.start();
            // The official addons on this server (BETA 1.0 Pilot 4): switched, and checked for updates, from the menu.
            addons = new com.github.blade.hvac.addons.AddonService(this, getConfig(), this::saveConfig,
                    getPluginMeta().getVersion(), getServer().getMinecraftVersion(), updates::checking,
                    updates::notifyAdmins,
                    () -> updates.channel() == com.github.blade.hvac.update.UpdateCheck.Channel.PILOT);
            getServer().getPluginManager().registerEvents(addons, this);
            api.setAddons(addons);
            addons.start();
            // EZdebug, built in (BETA 1.0 Pilot 5): link-tool vision, until EZdebug+ takes over.
            ezdebug = new com.github.blade.hvac.debug.EzDebug(this, registry, airflow, commandHandler.linkTool(),
                    switches::ezdebug, () -> addons.runs("EZdebugPlus"));
            getServer().getPluginManager().registerEvents(ezdebug, this);
            ezdebug.start();
            backups = new RegistryBackups(this, registry, getConfig(), this::saveConfig);
            backups.start();
            usageStats = com.github.blade.hvac.service.UsageStats.start(this);
            setup = new com.github.blade.hvac.gui.SetupWizard(this);
            getServer().getPluginManager().registerEvents(setup, this);
            try {
                tutorial = new com.github.blade.hvac.tutorial.TutorialService(this);
                getServer().getPluginManager().registerEvents(tutorial, this);
                tutorial.start();
            } catch (java.io.IOException | RuntimeException failed) {
                tutorial = null;
                getLogger().log(java.util.logging.Level.WARNING, "The first-system tutorial is unavailable", failed);
            }
            quickSettings = new QuickSettingsMenu(this, registry, airflow, displays, switches, backups, updates,
                    addons);
            getServer().getPluginManager().registerEvents(quickSettings, this);
            notices = StartupNotices.loaded(this, registry.recoveredFrom(), registry.setAside(),
                    registry.keptAside(), registry.migratedFrom(), sizingStartedOff,
                    pilotTwoStart && backups.intervalHours() > 0, pilotTwoStart ? thermostatsWithoutVents() : 0);
            if (notices != null) {
                getServer().getPluginManager().registerEvents(notices, this);
                notices.tellOnline();
                if (registry.keptAside() > 0) getLogger().warning(registry.keptAside() + " entr"
                        + (registry.keptAside() == 1 ? "y" : "ies") + " in hvac.yml are kept aside. If this is"
                        + " intentional, run " + StartupNotices.REPAIR + " to discard them for good.");
            }
            getLogger().info("EZvac enabled: " + registry.thermostats().size()
                    + " thermostat(s), " + registry.equipment().size() + " equipment unit(s), "
                    + registry.vents().size() + " vent(s), "
                    + registry.settingsPanels().size() + " settings panel(s), "
                    + registry.dehumidifiers().size() + " dehumidifier(s), "
                    + registry.humidifiers().size() + " humidifier(s), "
                    + registry.purifiers().size() + " air purifier(s).");
        } catch (RuntimeException exception) {
            getLogger().log(Level.SEVERE, "EZvac could not start safely", exception);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    /**
     * BETA 1.0 still runs on 1.21.x (built for 1.21.1, the version every
     * ALPHA was built for), but only until BETA 2.x, which needs 26.1 or
     * newer. Null on Minecraft 26.1 and newer.
     */
    static String legacyServerWarning(String minecraftVersion) {
        if (minecraftVersion == null || !minecraftVersion.startsWith("1.")) return null;
        return "This server runs Minecraft " + minecraftVersion + ". EZvac BETA 1.x still supports 1.21.x,"
                + " but BETA 2.x will drop all of 1.21.x: it needs Minecraft 26.1 or newer. Update the server"
                + " before then; your EZvac save carries over unchanged.";
    }

    /**
     * Devices show on screens only (BETA 1.0 Pilot 4): a server that had
     * them off is told once at start-up that the setting is gone.
     */
    private ScreenService screensOnly() {
        if (getConfig().contains("displays.screens", true) && !getConfig().getBoolean("displays.screens", true))
            getLogger().warning("displays.screens: false is no longer read. Devices show on screens only since"
                    + " BETA 1.0 Pilot 4: they no longer write on their signs. The line can be removed from"
                    + " config.yml.");
        return new ScreenService(this);
    }

    /**
     * Writes settings added since the server's config.yml was made into it,
     * with their comments, without touching anything already there. Before
     * this, a server upgraded from an older release never saw new settings:
     * they applied with their defaults, but nobody knew they existed.
     */
    private void addNewSettingsToConfig() {
        File file = new File(getDataFolder(), "config.yml");
        YamlConfiguration current = new YamlConfiguration();
        try {
            current.load(file);
        } catch (IOException | InvalidConfigurationException failure) {
            // Never rewrite a file we could not read: that would lose the admin's edits.
            getLogger().warning("config.yml could not be read, so new settings were not added to it: "
                    + failure.getMessage());
            return;
        }
        YamlConfiguration bundled = new YamlConfiguration();
        try (InputStream input = Objects.requireNonNull(getResource("config.yml"), "bundled config.yml")) {
            bundled.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException failure) {
            getLogger().log(Level.WARNING, "Could not read the bundled config.yml", failure);
            return;
        }
        // What seasons.yml was counted in, if it doesn't say (BETA 1.0 Pilot 4).
        seasonDaysBefore = current.getInt("seasons.days-per-season", 15);
        List<String> added = ConfigUpdater.upgrade(current, bundled);
        if (added.isEmpty()) return;
        // Building size arrived with this start, on an upgraded server: it starts off, and admins are told.
        sizingStartedOff = added.contains("sizing.enabled");
        // Backups went on and vents became required with this start (BETA 1.0 Pilot 2): admins are told once.
        pilotTwoStart = added.contains(ConfigUpdater.PILOT_2);
        File backup = new File(getDataFolder(), "config.yml.before-" + getPluginMeta().getVersion() + ".bak");
        try {
            if (!backup.exists()) Files.copy(file.toPath(), backup.toPath());
            current.save(file);
        } catch (IOException failure) {
            getLogger().log(Level.WARNING, "Could not add new settings to config.yml; it was left as it was",
                    failure);
            return;
        }
        reloadConfig();
        getLogger().info("Added " + added.size() + " new setting(s) to config.yml ("
                + String.join(", ", ConfigUpdater.topLevel(added)) + "). Existing settings were not changed,"
                + " except stock values this release moves on (see the changelog); the previous file was kept as "
                + backup.getName() + ".");
    }

    /**
     * The sounds from config.yml. A key the server doesn't know is played
     * anyway, since a resource pack may add it, but is pointed out once.
     */
    private SoundSettings loadSounds() {
        SoundSettings sounds = SoundSettings.load(getConfig(), getLogger()::warning);
        Set<String> unknown = new TreeSet<>();
        for (SoundSettings.Event event : SoundSettings.Event.values())
            for (SoundSettings.Cue cue : sounds.get(event)) {
                NamespacedKey key = NamespacedKey.fromString(cue.sound());
                if (key == null || Registry.SOUNDS.get(key) == null) unknown.add(cue.sound());
            }
        if (!unknown.isEmpty())
            getLogger().warning("audio.sounds names sounds this server doesn't have: " + String.join(", ", unknown)
                    + ". They are only heard if a resource pack adds them.");
        return sounds;
    }

    /** Only reached when PlaceholderAPI is enabled, so its classes are never needed otherwise. */
    private void registerPlaceholders() {
        try {
            PlaceholderApiBridge bridge = PlaceholderApiBridge.register(this, hud);
            if (bridge == null) {
                getLogger().warning("PlaceholderAPI refused the %ezvac_*% placeholders.");
                return;
            }
            placeholderUnregister = bridge::unregister;
            hud.setPlaceholdersActive(true);
            getLogger().info("Registered %ezvac_*% placeholders with PlaceholderAPI.");
        } catch (LinkageError | RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not register EZvac placeholders with PlaceholderAPI;"
                    + " the /hvac hud overlay still works.", failure);
        }
    }

    private StartupNotices notices;
    /** This start upgraded config.yml from before BETA 1.0, so building size starts off (and admins hear why). */
    private boolean sizingStartedOff;
    private boolean pilotTwoStart;
    /** config.yml's season length before this start's upgrade; 0 when it wasn't read. */
    private int seasonDaysBefore;

    /** Systems with units but no vent, which started before Pilot 2 and no longer do. */
    private int thermostatsWithoutVents() {
        int count = 0;
        for (com.github.blade.hvac.model.Thermostat thermostat : registry.thermostats())
            if (registry.thermostatFor(thermostat.system()) == thermostat
                    && registry.ventsFor(thermostat.system()).isEmpty()
                    && !registry.equipmentFor(thermostat.system()).isEmpty()) count++;
        return count;
    }

    /**
     * hvac.yml couldn't be loaded: EZvac stays enabled but runs nothing and
     * saves nothing. Admins hear why when they join, and /hvac says it, with
     * /hvac registry repair --force for an unreadable file.
     */
    private void stop(RuntimeException failure) {
        getLogger().log(Level.SEVERE, "EZvac is stopped: hvac.yml could not be loaded. Nothing runs and nothing"
                + " is saved until it is fixed or restored.", failure);
        boolean salvageable = failure instanceof HvacRegistry.LoadFailure load && load.salvageable();
        notices = StartupNotices.stopped(this, failure.getMessage(), salvageable);
        PluginCommand command = getCommand("hvac");
        if (command != null) {
            command.setExecutor(notices);
            command.setTabCompleter(notices);
        }
        getServer().getPluginManager().registerEvents(notices, this);
        // /hvac quicksettings opens recovery while stopped (BETA 1.0).
        com.github.blade.hvac.gui.RecoveryMenu recovery = new com.github.blade.hvac.gui.RecoveryMenu(this, notices);
        notices.setRecoveryMenu(recovery::open);
        getServer().getPluginManager().registerEvents(recovery, this);
        notices.tellOnline();
        if (salvageable) getLogger().severe("If this is intentional, run " + StartupNotices.REPAIR
                + " to keep what still reads and drop the broken parts, then restart.");
    }

    /** Whether this start stopped on hvac.yml. */
    public boolean stopped() { return notices != null && notices.stopped(); }

    /** A freezer's frost in its barrel (BETA 1.0 Pilot 7). */
    private com.github.blade.hvac.service.FreezerFrost frost;

    public com.github.blade.hvac.service.FreezerFrost frost() { return frost; }

    @Override
    public void onDisable() {
        // No frost is left in a barrel for a server without EZvac: it comes back from the save on the next start.
        if (frost != null) shutdownStep("frost", () -> frost.clearAll());
        if (menus != null) shutdownStep("menus", () -> menus.closeAll());
        // Everyone in the tutorial goes back where they were, with their things.
        if (tutorial != null) shutdownStep("tutorial", () -> tutorial.stop());
        if (quickSettings != null) shutdownStep("quickSettings", () -> quickSettings.closeAll());
        if (forecastMenu != null) shutdownStep("forecastMenu", () -> forecastMenu.closeAll());
        if (stationTask != null) shutdownStep("stationTask", () -> stationTask.cancel());
        if (smokeTask != null) shutdownStep("smokeTask", () -> smokeTask.cancel());
        if (sparkTask != null) shutdownStep("sparkTask", () -> sparkTask.cancel());
        if (backups != null) shutdownStep("backups", () -> backups.stop());
        if (usageStats != null) shutdownStep("usageStats", () -> usageStats.stop());
        shutdownStep("services", () -> getServer().getServicesManager().unregisterAll(this));
        if (api != null) shutdownStep("api", () -> api.clear());
        if (placeholderUnregister != null) shutdownStep("placeholderUnregister", () -> placeholderUnregister.run());
        if (hud != null) shutdownStep("hud", () -> hud.shutdown());
        if (updates != null) shutdownStep("updates", () -> updates.stop());
        if (addons != null) shutdownStep("addons", () -> addons.stop());
        if (ezdebug != null) shutdownStep("ezdebug", () -> ezdebug.stop());
        if (controllerTask != null) shutdownStep("controllerTask", () -> controllerTask.cancel());
        if (airflowTask != null) shutdownStep("airflowTask", () -> airflowTask.cancel());
        if (bubbleTask != null) shutdownStep("bubbleTask", () -> bubbleTask.cancel());
        if (panelTask != null) shutdownStep("panelTask", () -> panelTask.cancel());
        if (api != null) shutdownStep("api controls", () -> api.stopControls());
        if (displays != null) shutdownStep("displays", () -> displays.screens().removeAll());
        if (registry != null) shutdownStep("saving hvac.yml", () -> {
            registry.shutdownEquipment();
            registry.save(true); // shutdown must not hand work to the scheduler
        });
        if (seasons != null) shutdownStep("seasons", () -> seasons.save());
        if (switches != null) shutdownStep("switches", () -> switches.uninstall());
        if (registry != null && !registry.isWritable())
            getLogger().warning("EZvac disabled without saving: hvac.yml could not be loaded, so it was left untouched.");
        else
            getLogger().info("EZvac disabled; owned loaded outputs were retracted and state was saved.");
    }

    /**
     * One step of shutting down: one that fails is logged and the rest still run, so a failed save can't
     * leave seasons unsaved or the server switches installed across a reload.
     */
    private void shutdownStep(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException failed) {
            getLogger().log(java.util.logging.Level.SEVERE, "Shutting down: " + what + " failed", failed);
        }
    }

    /** What each part of EZvac costs the tick (BETA 1.0 Pilot 4): quick settings' Health page and /hvac stats. */
    private final com.github.blade.hvac.service.TickCost tickCost =
            new com.github.blade.hvac.service.TickCost(() -> getServer().getCurrentTick());

    public com.github.blade.hvac.service.TickCost tickCost() { return tickCost; }

    private void runController(long elapsedTicks) {
        if (!isEnabled() || controller == null) return;
        long started = System.nanoTime(), screens = 0L;
        try {
            advanceSeasons();
            weather.advance(elapsedTicks);
            units.prepare();
            HvacController.CycleResult result = controller.cycle(elapsedTicks);
            for (EquipmentUnit unit : result.started()) ApiEvents.equipmentChanged(unit, true);
            for (EquipmentUnit unit : result.stopped()) ApiEvents.equipmentChanged(unit, false);
            ClimateUnitService.Changes unitChanges = units.afterCycle(elapsedTicks);
            runningUnits = unitChanges.running();
            audio.applyTransitions(result);
            audio.applyUnitTransitions(unitChanges);
            audio.tickHum(result.running(), unitChanges.running(), elapsedTicks);
            audio.tickVents(result.running(), elapsedTicks);
            if (result.prunedDevices() > 0)
                getLogger().info("Removed " + result.prunedDevices() + " missing HVAC device record(s).");

            if (elapsedTicks > 0) {
                displays.advanceAutoFlip(elapsedTicks);
                ticksSinceDisplay += elapsedTicks;
                ticksSinceSave += elapsedTicks;
                long drawing = System.nanoTime();
                if (ticksSinceDisplay >= settings.displayPeriodTicks()) {
                    ticksSinceDisplay %= settings.displayPeriodTicks();
                    displays.refreshAll(true);
                } else {
                    displays.refreshAll(false);
                }
                screens += System.nanoTime() - drawing;
                if (ticksSinceSave >= settings.savePeriodTicks()) {
                    ticksSinceSave %= settings.savePeriodTicks();
                    // Half a cycle later: gathering the save takes as long as a cycle on a big server, and with the
                    // screens' full redraw, due in this same tick too, the three made one long tick.
                    getServer().getScheduler().runTaskLater(this, this::saveNow,
                            Math.max(1L, settings.controllerPeriodTicks() / 2));
                }
            } else {
                long drawing = System.nanoTime();
                displays.refreshAll(false);
                screens += System.nanoTime() - drawing;
            }
        } catch (RuntimeException exception) {
            // Per-device failures are already isolated by HvacController. This
            // is the final lifecycle guard for truly systemic failures.
            getLogger().log(Level.SEVERE, "EZvac controller cycle failed", exception);
        } finally {
            long away = controller == null ? 0L : controller.unloadedNanos();
            tickCost.add("Controller", System.nanoTime() - started - screens - away);
            tickCost.add("Screens", screens);
            // Systems running out of reach (BETA 1.0 Pilot 8), apart so servers can see what they cost.
            if (away > 0L) tickCost.add("Unloaded", away);
        }
    }

    /** The periodic save. Stopping EZvac cancels one still waiting and saves everything itself. */
    private void saveNow() {
        long started = System.nanoTime();
        try {
            registry.save();
            seasons.save();
        } catch (RuntimeException exception) {
            getLogger().log(Level.SEVERE, "EZvac's periodic save failed", exception);
        } finally {
            tickCost.add("Controller", System.nanoTime() - started);
        }
    }

    /** Coalesces command/event reconciliation requests into one zero-time cycle. */
    public void requestImmediateSync() {
        if (!isEnabled() || controller == null || immediateSyncQueued) return;
        immediateSyncQueued = true;
        getServer().getScheduler().runTask(this, () -> {
            try {
                runController(0L);
            } finally {
                immediateSyncQueued = false;
            }
        });
    }

    public HvacSettings settings() { return settings; }

    public HvacRegistry registry() { return registry; }

    public com.github.blade.hvac.addons.AddonService addons() { return addons; }

    /** Whether one of EZvac's statistics charts is sent (BETA 1.0 Pilot 9): metrics.<chart>, on unless set false. */
    public boolean statOn(String chart) { return getConfig().getBoolean("metrics." + chart, true); }

    /** Switches one chart; it takes at the next report. */
    public void setStat(String chart, boolean on) {
        getConfig().set("metrics." + chart, on);
        saveConfig();
    }

    /** Anonymous usage statistics (BETA 1.0 Pilot 9); null while off. */
    private com.github.blade.hvac.service.UsageStats usageStats;

    /** Whether EZvac sends anonymous usage statistics to bStats. */
    public boolean usageStatsOn() { return getConfig().getBoolean("metrics.enabled", true); }

    /** Switches anonymous usage statistics on or off, at once and in config.yml (quick settings). */
    public void setUsageStats(boolean on) {
        getConfig().set("metrics.enabled", on);
        saveConfig();
        if (usageStats != null) {
            usageStats.stop();
            usageStats = null;
        }
        if (on) usageStats = com.github.blade.hvac.service.UsageStats.start(this);
    }
    public ClimateSettings climate() { return climate; }

    /** Air quality and what burns in each space (3.2). */
    public AirQualityService airQuality() { return airQuality; }
    public WeatherService weather() { return weather; }
    public SeasonService seasons() { return seasons; }
    public ControlMenus menus() { return menus; }
    public HvacController controller() { return controller; }
    public UpdateNotifier updates() { return updates; }

    public ClimateHudService hud() { return hud; }

    public ServerSwitches switches() { return switches; }

    public RegistryBackups backups() { return backups; }

    /** The first-start setup (BETA 1.0 Pilot 10). */
    private com.github.blade.hvac.gui.SetupWizard setup;

    public com.github.blade.hvac.gui.SetupWizard setup() { return setup; }

    /** Build your first system (BETA 1.0 Pilot 10); null when its hut couldn't be read. */
    private com.github.blade.hvac.tutorial.TutorialService tutorial;

    public com.github.blade.hvac.tutorial.TutorialService tutorial() { return tutorial; }

    /** Whether the first-start setup has been done (or chosen not to be): setup.done. */
    public boolean setupDone() { return getConfig().getBoolean("setup.done", true); }

    public void setSetupDone(boolean done) {
        getConfig().set("setup.done", done);
        saveConfig();
    }
    public QuickSettingsMenu quickSettings() { return quickSettings; }
    public WeatherStationService weatherStations() { return weatherStations; }
    public ForecastMenu forecastMenu() { return forecastMenu; }

    /**
     * Offers EZvac's public API to other plugins (2.1) and connects
     * its events: per-player readings ride on the HUD's updates, and a turning
     * season is reported by the calendar.
     */
    private void registerApi() {
        api = new EzvacApiImpl(getPluginMeta().getVersion(), settings, registry, controller, airflow, outdoor, seasons,
                hud, getLogger());
        api.setControls(controls, this);
        getServer().getServicesManager().register(EzvacApi.class, api, this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(api, this);
        getServer().getPluginManager().registerEvents(api.sections(), this);
        hud.setObserver(api);
        hud.setSections(api.sections());
        registry.setObserver(api);
        seasons.setListener((worldId, from) -> {
            World world = getServer().getWorld(worldId);
            if (world != null) api.season(world).ifPresent(now ->
                    ApiEvents.seasonChanged(world, ApiViews.season(from), now));
        });
    }
    public OutdoorTemperatureService outdoor() { return outdoor; }
    public AirflowService airflow() { return airflow; }
    public ClimateUnitService units() { return units; }

    /** Each world with a sun looks at its clock, so its calendar moves on as the days pass. */
    private void advanceSeasons() {
        for (World world : getServer().getWorlds())
            if (world.getEnvironment() == World.Environment.NORMAL)
                seasons.advance(world.getUID(), world.getName(), world.getFullTime());
    }
}
