package com.github.blade.hvac.gui;

import com.github.blade.hvac.HvacPlugin;
import com.github.blade.hvac.api.control.ControlSource;
import com.github.blade.hvac.api.event.DeviceControlEvent;
import com.github.blade.hvac.api.event.ThermostatTargetChangeEvent;
import com.github.blade.hvac.config.ClimateSettings;
import com.github.blade.hvac.config.HvacSettings;
import com.github.blade.hvac.config.TemperatureUnit;
import com.github.blade.hvac.integration.api.ApiEvents;
import com.github.blade.hvac.model.BlockKey;
import com.github.blade.hvac.model.AirPurifier;
import com.github.blade.hvac.model.Freezer;
import com.github.blade.hvac.model.FridgeFreezer;
import com.github.blade.hvac.model.Refrigerator;
import com.github.blade.hvac.config.RefrigerationSettings;
import com.github.blade.hvac.model.Attention;
import com.github.blade.hvac.model.OperatingMode;
import com.github.blade.hvac.model.ClimateUnit;
import com.github.blade.hvac.model.OperatingProfile;
import com.github.blade.hvac.model.SettingsPanel;
import com.github.blade.hvac.model.Thermostat;
import com.github.blade.hvac.service.AirText;
import com.github.blade.hvac.service.DisplayService;
import com.github.blade.hvac.service.HvacRegistry;
import com.github.blade.hvac.simulation.Psychrometrics;
import com.github.blade.hvac.simulation.SizingModel;
import com.github.blade.hvac.lang.Lang;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static com.github.blade.hvac.lang.Lang.arg;

/**
 * The control menu a thermostat's or a dehumidifier's/humidifier's sign opens
 * (2.1), in place of editing the sign: coloured panes raise and lower
 * the setpoint, a lever switches it on or off. Raising is on the left, lowering
 * on the right, the biggest steps on top. Main thread only.
 */
public final class ControlMenus implements Listener {
    /** Rows of 9: 0-8 on top, 9-17 in the middle, 18-26 at the bottom. */
    static final int RAISE_5 = 2, RAISE_1 = 11, RAISE_TENTH = 20;
    static final int LOWER_5 = 6, LOWER_1 = 15, LOWER_TENTH = 24;
    static final int INFO = 13, POWER = 22;
    /**
     * The top row (BETA 1.0 Pilot 2): what needs attention on the left, the
     * system's profile in the middle (what a settings panel sets, here too),
     * and the system's size on the right.
     */
    static final int ATTENTION = 0, PROFILE = 4, SYSTEM = 8;
    /** A freezer's defrost (BETA 1.0 Pilot 7): start one now, and whether it defrosts on its own. */
    static final int DEFROST = 20, AUTO_DEFROST = 24;
    /** A refrigerator's fridge, along the top row (its freezer is the middle row). */
    static final int FRIDGE_RAISE = 2, FRIDGE_INFO = 4, FRIDGE_LOWER = 6;
    /** Humidity only moves in fives, on the middle row. */
    static final int HUMIDITY_RAISE = 11, HUMIDITY_LOWER = 15;

    private enum Device { THERMOSTAT, CLIMATE_UNIT }

    /** Which device an open menu belongs to; looked up again on every click, so a removed device just closes it. */
    private static final class Menu implements InventoryHolder {
        final Device device;
        final BlockKey position;
        Inventory inventory;

        Menu(Device device, BlockKey position) {
            this.device = device;
            this.position = position;
        }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private final HvacPlugin plugin;
    private final HvacRegistry registry;
    private final DisplayService displays;
    private final HvacSettings settings;
    private final ClimateSettings climate;

    public ControlMenus(HvacPlugin plugin, HvacRegistry registry, DisplayService displays, HvacSettings settings,
                        ClimateSettings climate) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.displays = Objects.requireNonNull(displays, "displays");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.climate = Objects.requireNonNull(climate, "climate");
    }

    public void open(Player player, Thermostat thermostat) {
        Menu menu = new Menu(Device.THERMOSTAT, thermostat.position());
        menu.inventory = Bukkit.createInventory(menu, 27, Lang.message(thermostat.pool() ? "menu.control.title.pool"
                : "menu.control.title.room", arg("name", thermostat.id())));
        draw(menu);
        player.openInventory(menu.inventory);
    }

    public void open(Player player, ClimateUnit unit) {
        Menu menu = new Menu(Device.CLIMATE_UNIT, unit.position());
        menu.inventory = Bukkit.createInventory(menu, 27,
                Lang.message("menu.control.title.unit", arg("name", unit.label()),
                        arg("kind", unit.kind().displayName().toLowerCase(Locale.ROOT))));
        draw(menu);
        player.openInventory(menu.inventory);
    }

    private void draw(Menu menu) {
        Inventory inventory = menu.inventory;
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "), List.of());
        for (int slot = 0; slot < inventory.getSize(); slot++) inventory.setItem(slot, filler);
        if (menu.device == Device.THERMOSTAT) {
            Thermostat thermostat = registry.thermostatAt(menu.position);
            if (thermostat != null) drawThermostat(inventory, thermostat);
        } else {
            ClimateUnit unit = registry.climateUnitAt(menu.position);
            if (unit != null) drawUnit(inventory, unit);
        }
    }

    private void drawThermostat(Inventory inventory, Thermostat thermostat) {
        TemperatureUnit units = settings.units();
        String unit = units.name();
        inventory.setItem(RAISE_5, step(Material.BLACK_STAINED_GLASS_PANE, "+5 " + unit, NamedTextColor.WHITE));
        inventory.setItem(RAISE_1, step(Material.GREEN_STAINED_GLASS_PANE, "+1 " + unit, NamedTextColor.DARK_GREEN));
        inventory.setItem(RAISE_TENTH, step(Material.LIME_STAINED_GLASS_PANE, "+0.1 " + unit, NamedTextColor.GREEN));
        inventory.setItem(LOWER_5, step(Material.WHITE_STAINED_GLASS_PANE, "-5 " + unit, NamedTextColor.WHITE));
        inventory.setItem(LOWER_1, step(Material.RED_STAINED_GLASS_PANE, "-1 " + unit, NamedTextColor.RED));
        inventory.setItem(LOWER_TENTH, step(Material.ORANGE_STAINED_GLASS_PANE, "-0.1 " + unit, NamedTextColor.GOLD));
        double minimum = thermostat.pool() ? settings.poolMinimumTargetF() : settings.minimumTargetF();
        double maximum = thermostat.pool() ? settings.poolMaximumTargetF() : settings.maximumTargetF();
        List<Component> lore = new ArrayList<>();
        lore.add(thermostat.hasRoomDewPoint() ? lore("menu.control.now-rh", arg("now", units.degrees(thermostat.roomF())),
                arg("rh", Math.round(Psychrometrics.relativeHumidity(thermostat.roomF(), thermostat.roomDewPointF()))))
                : lore("menu.control.now", arg("now", units.degrees(thermostat.roomF()))));
        lore.add(lore("menu.control.range", arg("low", units.degrees(minimum)), arg("high", units.degrees(maximum))));
        inventory.setItem(INFO, item(Material.DAYLIGHT_DETECTOR,
                Lang.message("menu.control.set", arg("target", units.degrees(thermostat.targetF()))), lore));
        inventory.setItem(POWER, power(thermostat.enabled(), Lang.text("menu.control.system-power")));
        inventory.setItem(PROFILE, profile(registry.profileFor(thermostat.system())));
        SizingModel.Assessment cooling = assess(thermostat, OperatingMode.COOLING);
        SizingModel.Assessment heating = assess(thermostat, OperatingMode.HEATING);
        OperatingProfile profile = registry.profileFor(thermostat.system());
        OperatingMode needed = thermostat.enabled() ? com.github.blade.hvac.service.HvacController.neededMode(
                thermostat.mode(), thermostat.roomF(), thermostat.targetF(), settings) : null;
        inventory.setItem(ATTENTION, attention(thermostat.attention(), thermostat.pool(), cooling, heating, profile,
                betterProfile(thermostat, profile), needed));
        inventory.setItem(SYSTEM, system(thermostat, cooling, heating));
    }

    private SizingModel.Assessment assess(Thermostat thermostat, OperatingMode mode) {
        return plugin.controller() == null ? null : plugin.controller().assess(thermostat.system(), mode);
    }

    /**
     * The first faster profile on which the system would no longer be
     * undersized for what it is short of now (BETA 1.0 Pilot 2), or null when
     * none would do or it isn't short.
     */
    private OperatingProfile betterProfile(Thermostat thermostat, OperatingProfile profile) {
        if (plugin.controller() == null || !thermostat.attention().contains(Attention.UNDERSIZED)) return null;
        for (OperatingProfile faster : List.of(OperatingProfile.NORMAL, OperatingProfile.TURBO)) {
            if (faster.ordinal() <= profile.ordinal()) continue;
            boolean enough = true;
            for (OperatingMode mode : List.of(OperatingMode.COOLING, OperatingMode.HEATING)) {
                SizingModel.Assessment sized = plugin.controller().assess(thermostat.system(), mode, faster);
                if (sized != null && sized.installed() > 0.0 && sized.undersized()) enough = false;
            }
            if (enough) return faster;
        }
        return null;
    }

    /** {@code Eco}: a profile as players read it. */
    private static String title(OperatingProfile profile) {
        return Lang.text(Lang.key("menu.control.profile-name", profile.name()));
    }

    /**
     * What needs attention, each with what to do about it, or that all is
     * well. The screen only counts them beside its ⚠.
     */
    static ItemStack attention(java.util.Set<Attention> attention, boolean pool, SizingModel.Assessment cooling,
                               SizingModel.Assessment heating, OperatingProfile profile,
                               OperatingProfile betterProfile, OperatingMode needed) {
        if (attention.isEmpty())
            return item(Material.LIME_DYE, Lang.message("menu.control.attention.all-good"),
                    List.of(lore("menu.control.attention.nothing")));
        List<Component> lore = new ArrayList<>();
        for (Attention each : attention) {
            switch (each) {
                case NO_UNITS -> {
                    lore.add(lore("menu.control.attention.no-units"));
                    lore.add(lore("menu.control.attention.no-units-fix"));
                }
                case NO_VENTS -> {
                    lore.add(lore(pool ? "menu.control.attention.no-water-vent" : "menu.control.attention.no-vent"));
                    lore.add(lore(pool ? "menu.control.attention.no-water-vent-fix" : "menu.control.attention.no-vent-fix"));
                }
                case UNITS_OFF -> {
                    lore.add(lore("menu.control.attention.units-off"));
                    lore.add(lore("menu.control.attention.units-off-fix"));
                }
                case CANT_KEEP_UP -> {
                    lore.add(lore(needed == OperatingMode.COOLING ? "menu.control.attention.cant-cool"
                            : "menu.control.attention.cant-heat"));
                    lore.add(lore("menu.control.attention.cant-keep-up-fix"));
                }
                case UNDERSIZED -> {
                    // Only for the mode it runs or would start in, as the count judges it.
                    SizingModel.Assessment judged = needed == OperatingMode.COOLING ? cooling
                            : needed == OperatingMode.HEATING ? heating : null;
                    for (SizingModel.Assessment sized : java.util.Arrays.asList(cooling, heating))
                        if (sized == judged && sized != null && sized.installed() > 0.0 && sized.undersized())
                            lore.add(lore(profile == OperatingProfile.NORMAL
                                    ? (sized == cooling ? "menu.control.attention.undersized-cooling"
                                    : "menu.control.attention.undersized-heating")
                                    : (sized == cooling ? "menu.control.attention.undersized-cooling-on"
                                    : "menu.control.attention.undersized-heating-on"),
                                    arg("profile", title(profile)), arg("has", ratio(sized))));
                    lore.add(betterProfile == null ? lore("menu.control.attention.undersized-fix")
                            : lore("menu.control.attention.undersized-profile", arg("profile", title(betterProfile))));
                }
            }
        }
        int count = attention.size();
        return item(Material.YELLOW_DYE, Lang.message(count == 1 ? "menu.control.attention.one"
                : "menu.control.attention.many", arg("count", count)), lore);
    }

    /** The system: what's linked, and with building size on, its size and what it has of what it needs. */
    private ItemStack system(Thermostat thermostat, SizingModel.Assessment cooling, SizingModel.Assessment heating) {
        List<Component> lore = new ArrayList<>();
        int unitCount = registry.equipmentFor(thermostat.system()).size();
        int ventCount = registry.ventsFor(thermostat.system()).size();
        lore.add(lore("menu.control.system.linked", arg("units", Lang.text(unitCount == 1 ? "menu.control.system.unit"
                : "menu.control.system.units", arg("n", unitCount))), arg("vents", Lang.text(thermostat.pool()
                ? (ventCount == 1 ? "menu.control.system.water-vent" : "menu.control.system.water-vents")
                : (ventCount == 1 ? "menu.control.system.vent" : "menu.control.system.vents"),
                arg("n", ventCount)))));
        if (plugin.controller() == null || !plugin.controller().sizing().enabled())
            lore.add(lore("menu.control.system.size-off"));
        else if (cooling == null)
            lore.add(lore("menu.control.system.unmapped"));
        else {
            lore.add(lore(cooling.water() ? "menu.control.system.size-water" : "menu.control.system.size-air",
                    arg("size", String.format(Locale.US, "%,d", cooling.size()))));
            if (!cooling.water()) lore.add(cooling.openings() == 0
                    ? lore("menu.control.system.openings", arg("openings", cooling.openings()))
                    : lore("menu.control.system.openings-leaks", arg("openings", cooling.openings()),
                    arg("leaks", String.format(Locale.US, "%.1f", cooling.openness()))));
            for (SizingModel.Assessment sized : java.util.Arrays.asList(cooling, heating))
                if (sized != null && sized.installed() > 0.0)
                    lore.add(Lang.message(sized == cooling ? "menu.control.system.cooling-has"
                            : "menu.control.system.heating-has", arg("has", ratio(sized)))
                            .color(sized.undersized() ? NamedTextColor.GOLD : NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false));
        }
        return item(thermostat.pool() ? Material.PRISMARINE_BRICKS : Material.BRICKS,
                Lang.message(thermostat.pool() ? "menu.control.system.pool" : "menu.control.system.title"), lore);
    }

    /** "2.0 of 3.0": what a system has of what it needs. */
    private static String ratio(SizingModel.Assessment sized) {
        String[] parts = sized.ratio().split("/", 2);
        return Lang.text("command.size.of", arg("has", parts[0]), arg("needs", parts.length > 1 ? parts[1] : ""));
    }

    /** A line of lore in its template's colours, upright as menus show it. */
    static Component lore(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... args) {
        return Lang.message(key, args).decoration(TextDecoration.ITALIC, false);
    }

    /**
     * The profile button: what the system runs on, what each does, and how to
     * change it, coloured as a settings panel shows it.
     */
    static ItemStack profile(OperatingProfile profile) {
        NamedTextColor color = profileColor(profile);
        List<Component> lore = new ArrayList<>();
        for (OperatingProfile each : OperatingProfile.values())
            lore.add(Component.text((each == profile ? "● " : "  ") + Lang.text("menu.control.profile.line",
                    arg("profile", Lang.text(Lang.key("names.profile", each.name()))), arg("what", Lang.text(Lang.key("menu.control.profile.what", each.name())))),
                    each == profile ? profileColor(each) : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(lore("menu.control.profile.which-1"));
        lore.add(lore("menu.control.profile.which-2"));
        lore.add(lore("menu.control.profile.click"));
        return item(Material.COMPARATOR, Lang.message("menu.control.profile.title", arg("profile", Lang.text(Lang.key("names.profile", profile.name()))))
                .color(color).decorate(TextDecoration.BOLD), lore);
    }

    static NamedTextColor profileColor(OperatingProfile profile) {
        return switch (profile) {
            case ECO -> NamedTextColor.GREEN;
            case NORMAL -> NamedTextColor.AQUA;
            case TURBO -> NamedTextColor.GOLD;
        };
    }

    private void drawUnit(Inventory inventory, ClimateUnit unit) {
        if (unit instanceof AirPurifier purifier) {
            drawPurifier(inventory, purifier);
            return;
        }
        if (unit instanceof Refrigerator refrigerator) {
            drawRefrigerator(inventory, refrigerator);
            return;
        }
        inventory.setItem(HUMIDITY_RAISE, step(Material.BLACK_STAINED_GLASS_PANE, "+5%", NamedTextColor.WHITE));
        inventory.setItem(HUMIDITY_LOWER, step(Material.WHITE_STAINED_GLASS_PANE, "-5%", NamedTextColor.WHITE));
        int[] range = range(unit);
        double humidity = unit.lastHumidity();
        inventory.setItem(INFO, item(Material.DAYLIGHT_DETECTOR,
                Lang.message("menu.control.set", arg("target", unit.setpoint() + "%")),
                List.of(lore("menu.control.now", arg("now", Double.isFinite(humidity) ? Math.round(humidity) + "%" : "--%")),
                        lore("menu.control.range", arg("low", range[0] + "%"), arg("high", range[1] + "%")))));
        inventory.setItem(POWER, power(unit.powered(), unit.kind().displayName()));
    }

    /**
     * An air purifier has fan speeds instead of a setpoint (3.2): Low, Medium
     * and High, and Auto, which picks one from the air. The one it is on glints.
     */
    private void drawPurifier(Inventory inventory, AirPurifier purifier) {
        for (int i = 0; i < PURIFIER_MODES.length; i++) {
            AirPurifier.Mode mode = PURIFIER_MODES[i];
            boolean on = purifier.mode() == mode;
            ItemStack button = item(PURIFIER_PANES[i], Component.text((on ? "● " : "") + mode.displayName(),
                    on ? NamedTextColor.GREEN : NamedTextColor.WHITE).decorate(TextDecoration.BOLD),
                    List.of(lore(Lang.key("menu.control.purifier", mode.name()))));
            if (on) button.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
            inventory.setItem(PURIFIER_SLOTS[i], button);
        }
        List<Component> lore = new ArrayList<>();
        lore.add(lore("menu.control.now", arg("now", AirText.aqi(purifier.lastAir()))));
        lore.add(lore("menu.control.running", arg("mode", purifier.modeText())));
        lore.add(lore("menu.control.filter", arg("percent", Math.round(purifier.filter() * 100))));
        inventory.setItem(INFO, item(Material.TUBE_CORAL_BLOCK,
                Component.text(purifier.mode().displayName(), NamedTextColor.AQUA), lore));
        inventory.setItem(POWER, power(purifier.powered(), purifier.kind().displayName()));
    }

    /**
     * A fridge or freezer (BETA 1.0 Pilot 7): its setpoint a degree at a time,
     * its inside temperature and what it is doing, and its power.
     */
    private void drawRefrigerator(Inventory inventory, Refrigerator refrigerator) {
        TemperatureUnit units = settings.units();
        inventory.setItem(HUMIDITY_RAISE, step(Material.ORANGE_STAINED_GLASS_PANE, "+1°", NamedTextColor.WHITE));
        inventory.setItem(HUMIDITY_LOWER, step(Material.LIGHT_BLUE_STAINED_GLASS_PANE, "-1°", NamedTextColor.WHITE));
        double inside = refrigerator.insideF();
        String insideText = Double.isFinite(inside) ? units.format(inside, 1) : "--";
        inventory.setItem(INFO, item(refrigerator instanceof Freezer ? Material.PACKED_ICE : Material.BARREL,
                Lang.message(refrigerator instanceof FridgeFreezer ? "menu.control.freezer-set" : "menu.control.set",
                        arg("target", units.format(refrigerator.setpoint(), 0))),
                List.of(refrigerator instanceof com.github.blade.hvac.model.MiniFridge mini && Double.isFinite(mini.chillerF())
                                ? lore("menu.control.inside-chiller", arg("inside", insideText),
                                arg("chiller", units.format(mini.chillerF(), 1)))
                                : lore("menu.control.inside", arg("inside", insideText)),
                        gray(com.github.blade.hvac.service.DisplayService.word(refrigerator.activity())),
                        lore("menu.control.range", arg("low", units.format(refrigerator.minimumF(), 0)),
                                arg("high", units.format(refrigerator.maximumF(), 0))))));
        inventory.setItem(POWER, power(refrigerator.powered(), refrigerator.kind().displayName()));
        if (refrigerator instanceof FridgeFreezer both) {
            inventory.setItem(FRIDGE_RAISE, step(Material.ORANGE_STAINED_GLASS_PANE,
                    Lang.text("menu.control.fridge-step", arg("step", "+1°")), NamedTextColor.WHITE));
            inventory.setItem(FRIDGE_LOWER, step(Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                    Lang.text("menu.control.fridge-step", arg("step", "-1°")), NamedTextColor.WHITE));
            double fridge = both.fridgeInsideF();
            inventory.setItem(FRIDGE_INFO, item(Material.BARREL,
                    Lang.message("menu.control.fridge-set", arg("target", units.format(both.fridgeSetpoint(), 0))),
                    List.of(lore("menu.control.inside", arg("inside", Double.isFinite(fridge) ? units.format(fridge, 1) : "--")),
                            lore(both.fridgeDoorOpen() ? "menu.control.door-open" : "menu.control.top-barrel"),
                            lore("menu.control.range", arg("low", units.format(RefrigerationSettings.FRIDGE_MINIMUM_F, 0)),
                                    arg("high", units.format(RefrigerationSettings.FRIDGE_MAXIMUM_F, 0))))));
            inventory.setItem(HUMIDITY_RAISE, step(Material.ORANGE_STAINED_GLASS_PANE,
                    Lang.text("menu.control.freezer-step", arg("step", "+1°")), NamedTextColor.WHITE));
            inventory.setItem(HUMIDITY_LOWER, step(Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                    Lang.text("menu.control.freezer-step", arg("step", "-1°")), NamedTextColor.WHITE));
        }
        if (refrigerator instanceof Freezer freezer) {
            int frost = (int) Math.round(freezer.frost() * 100);
            inventory.setItem(DEFROST, item(Material.BLUE_ICE, Lang.message(freezer.defrosting()
                            ? "menu.control.defrosting" : "menu.control.defrost-now"),
                    List.of(lore("menu.control.frost", arg("frost", frost)),
                            lore("menu.control.defrost-1"),
                            lore("menu.control.defrost-2"),
                            freezer.hasAutoDefrost() ? gray("") : lore("menu.control.never-defrosts"))));
            if (freezer.hasAutoDefrost()) inventory.setItem(AUTO_DEFROST, item(freezer.autoDefrost() ? Material.LIME_DYE : Material.RED_DYE,
                    Lang.message(freezer.autoDefrost() ? "menu.control.auto-defrost-on" : "menu.control.auto-defrost-off"),
                    List.of(lore(freezer.autoDefrost() ? "menu.control.auto-defrost-on-lore" : "menu.control.auto-defrost-off-lore"),
                            lore(freezer.autoDefrost() ? "menu.control.click-off" : "menu.control.click-on"))));
        }
    }

    /** An air purifier's modes, along the top row. */
    private static final AirPurifier.Mode[] PURIFIER_MODES = AirPurifier.Mode.values();
    static final int[] PURIFIER_SLOTS = {1, 3, 5, 7};
    private static final Material[] PURIFIER_PANES = {Material.LIGHT_BLUE_STAINED_GLASS_PANE,
            Material.CYAN_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE, Material.LIME_STAINED_GLASS_PANE};

    /** The setpoints a unit can be given: from its lowest preset to its highest. */
    private int[] range(ClimateUnit unit) {
        return switch (unit.kind()) {
            case DEHUMIDIFIER -> new int[] {climate.dehumidifier().minimumSetpoint(),
                    climate.dehumidifier().maximumSetpoint()};
            case HUMIDIFIER -> new int[] {climate.humidifier().minimumSetpoint(),
                    climate.humidifier().maximumSetpoint()};
            case AIR_PURIFIER -> new int[] {0, 0};    // it has modes, not a setpoint
            case FRIDGE, MINI_FRIDGE -> new int[] {RefrigerationSettings.FRIDGE_MINIMUM_F,
                    RefrigerationSettings.FRIDGE_MAXIMUM_F};
            case FREEZER -> new int[] {RefrigerationSettings.FREEZER_MINIMUM_F, RefrigerationSettings.FREEZER_MAXIMUM_F};
            case FRIDGE_FREEZER -> new int[] {RefrigerationSettings.REFRIGERATOR_FREEZER_MINIMUM_F,
                    RefrigerationSettings.REFRIGERATOR_FREEZER_MAXIMUM_F};
        };
    }

    /** How far from its device a menu still works, in blocks: a little past reach. */
    static final double REACH_BLOCKS = 8.0;

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        // Nothing moves in or out of a control menu, whichever inventory was clicked.
        event.setCancelled(true);
        if (event.getClickedInventory() != menu.inventory || !(event.getWhoClicked() instanceof Player player)) return;
        if (!player.hasPermission("ezvac.use") || !withinReach(player, menu.position)) {
            // Opened from the sign, it only works there, and only while the player may use it.
            plugin.getServer().getScheduler().runTask(plugin, () -> player.closeInventory());
            return;
        }
        boolean changed = menu.device == Device.THERMOSTAT
                ? clickThermostat(player, menu, event.getSlot(), event.isRightClick())
                : clickUnit(player, menu, event.getSlot());
        if (changed) {
            registry.markDirty();
            plugin.requestImmediateSync();
        }
        draw(menu);
    }

    private static boolean withinReach(Player player, BlockKey position) {
        var location = position.location();
        return location != null && location.getWorld().equals(player.getWorld())
                && location.add(0.5, 0.5, 0.5).distanceSquared(player.getLocation()) <= REACH_BLOCKS * REACH_BLOCKS;
    }

    /**
     * Closes every open control menu, when EZvac stops: with its listener
     * gone, the items in a menu left open could be taken out.
     */
    public void closeAll() {
        for (Player player : plugin.getServer().getOnlinePlayers())
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Menu) player.closeInventory();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }

    private boolean clickThermostat(Player player, Menu menu, int slot, boolean rightClick) {
        Thermostat thermostat = registry.thermostatAt(menu.position);
        if (thermostat == null) {
            player.closeInventory();
            return false;
        }
        if (slot == PROFILE) {
            OperatingProfile now = registry.profileFor(thermostat.system());
            OperatingProfile next = rightClick ? now.previous() : now.next();
            if (!permit(player, thermostat.position(), DeviceControlEvent.Setting.PROFILE,
                    com.github.blade.hvac.api.ThermostatView.Profile.valueOf(next.name()))) return false;
            registry.setProfile(thermostat.system(), next);
            click(player, true);
            SettingsPanel panel = registry.settingsPanelFor(thermostat.system());
            if (panel != null) displays.refreshSettingsPanel(panel, true);
            displays.refreshThermostat(thermostat, true);
            return true;
        }
        if (slot == POWER) {
            if (!permit(player, thermostat.position(), DeviceControlEvent.Setting.ENABLED, !thermostat.enabled()))
                return false;
            thermostat.setEnabled(!thermostat.enabled());
            click(player, true);
            displays.refreshThermostat(thermostat, true);
            return true;
        }
        double step = switch (slot) {
            case RAISE_5 -> 5.0;
            case RAISE_1 -> 1.0;
            case RAISE_TENTH -> 0.1;
            case LOWER_5 -> -5.0;
            case LOWER_1 -> -1.0;
            case LOWER_TENTH -> -0.1;
            default -> 0.0;
        };
        if (step == 0.0) return false;
        double minimum = thermostat.pool() ? settings.poolMinimumTargetF() : settings.minimumTargetF();
        double maximum = thermostat.pool() ? settings.poolMaximumTargetF() : settings.maximumTargetF();
        double target = Setpoints.stepTarget(thermostat.targetF(), step, settings.units(), minimum, maximum);
        boolean moved = Math.abs(target - thermostat.targetF()) > 1e-9;
        if (moved && !permit(player, thermostat.position(), DeviceControlEvent.Setting.TARGET, target)) return false;
        click(player, moved);
        if (!moved) return false;
        double previous = thermostat.targetF();
        thermostat.setTargetF(target, settings);
        ApiEvents.targetChanged(thermostat, previous, ThermostatTargetChangeEvent.Cause.MENU, plugin.controller());
        displays.refreshThermostat(thermostat, true);
        return true;
    }

    private boolean clickUnit(Player player, Menu menu, int slot) {
        ClimateUnit unit = registry.climateUnitAt(menu.position);
        if (unit == null) {
            player.closeInventory();
            return false;
        }
        int modeSlot = java.util.Arrays.stream(PURIFIER_SLOTS).boxed().toList().indexOf(slot);
        if (slot == POWER) {
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.POWER, !unit.powered())) return false;
            unit.setPowered(!unit.powered());
        } else if (unit instanceof AirPurifier purifier) {
            if (modeSlot < 0) return false;
            if (purifier.mode() == PURIFIER_MODES[modeSlot]) {
                click(player, false);
                return false;
            }
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.FAN,
                    com.github.blade.hvac.api.ClimateUnitView.Fan.valueOf(PURIFIER_MODES[modeSlot].name()))) return false;
            purifier.setMode(PURIFIER_MODES[modeSlot]);
        } else if (unit instanceof FridgeFreezer both && (slot == FRIDGE_RAISE || slot == FRIDGE_LOWER)) {
            int setpoint = both.fridgeSetpoint() + (slot == FRIDGE_RAISE ? 1 : -1);
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.FRIDGE_SETPOINT, setpoint)) return false;
            both.setFridgeSetpoint(setpoint);
            if (both.fridgeSetpoint() != setpoint) {
                click(player, false);
                return false;
            }
        } else if (unit instanceof Freezer freezer && slot == DEFROST) {
            if (freezer.defrosting()) {
                click(player, false);
                return false;
            }
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.DEFROST, Boolean.TRUE)) return false;
            freezer.startDefrost(climate.refrigeration());
        } else if (unit instanceof Freezer freezer && freezer.hasAutoDefrost() && slot == AUTO_DEFROST) {
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.AUTO_DEFROST, !freezer.autoDefrost()))
                return false;
            freezer.setAutoDefrost(!freezer.autoDefrost());
        } else if (unit instanceof Refrigerator refrigerator && (slot == HUMIDITY_RAISE || slot == HUMIDITY_LOWER)) {
            int setpoint = Math.max(refrigerator.minimumF(), Math.min(refrigerator.maximumF(),
                    refrigerator.setpoint() + (slot == HUMIDITY_RAISE ? 1 : -1)));
            if (setpoint == refrigerator.setpoint()) {
                click(player, false);
                return false;
            }
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.SETPOINT, setpoint)) return false;
            refrigerator.setSetpoint(setpoint);
        } else if (slot == HUMIDITY_RAISE || slot == HUMIDITY_LOWER) {
            int[] range = range(unit);
            int setpoint = Setpoints.stepHumidity(unit.setpoint(), slot == HUMIDITY_RAISE ? 5 : -5,
                    range[0], range[1]);
            if (setpoint == unit.setpoint()) {
                click(player, false);
                return false;
            }
            if (!permit(player, unit.position(), DeviceControlEvent.Setting.SETPOINT, setpoint)) return false;
            unit.setSetpoint(setpoint);
        } else return false;
        click(player, true);
        displays.refreshClimateUnit(unit, true);
        return true;
    }

    /**
     * Asks other plugins whether this player may make a change from the menu
     * ({@link DeviceControlEvent}, from the menu since API 1.14): a dull note
     * when one says no. The plugin that said no tells the player why.
     */
    private boolean permit(Player player, BlockKey key, DeviceControlEvent.Setting setting, Object value) {
        var controls = plugin.controls();
        if (controls == null) return true;
        ControlSource source = new ControlSource(ControlSource.Origin.MENU, java.util.Optional.empty(),
                java.util.Optional.of(player.getUniqueId()));
        if (controls.allowed(key, setting, value, source)) return true;
        click(player, false);
        return false;
    }

    /** A button click, or a dull note when it couldn't go any further. */
    static void click(Player player, boolean worked) {
        player.playSound(player, worked ? Sound.UI_BUTTON_CLICK : Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f,
                worked ? 1.2f : 0.7f);
    }

    private static ItemStack step(Material pane, String label, TextColor color) {
        return item(pane, Component.text(label, color).decorate(TextDecoration.BOLD), List.of());
    }

    private static ItemStack power(boolean on, String what) {
        return item(Material.LEVER, Lang.message(on ? "menu.control.power-on" : "menu.control.power-off", arg("what", what)),
                List.of(lore(on ? "menu.control.power-click-off" : "menu.control.power-click-on")));
    }

    static Component gray(String text) {
        return Component.text(text, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }
}
