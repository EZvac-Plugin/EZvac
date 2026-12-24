package com.github.blade.hvac.service;

import com.github.blade.hvac.config.TemperatureUnit;
import com.github.blade.hvac.lang.Lang;
import com.github.blade.hvac.simulation.Forecast;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a weather station's forecast reads (BETA 1.0), on its screen and in the
 * forecast menu. Temperatures are whole degrees.
 */
public final class StationText {
    private StationText() {}

    /** {@code 71°F}. */
    public static String temperature(double fahrenheit, TemperatureUnit units) {
        if (!Double.isFinite(fahrenheit)) return "--°" + units.name();
        return Math.round(units.fromF(fahrenheit)) + "°" + units.name();
    }

    /** {@code Hi 74° Lo 55°}. */
    public static String highLow(Forecast.Day day, TemperatureUnit units) {
        return Lang.text("station.high-low", Lang.arg("high", Math.round(units.fromF(day.highF()))), Lang.arg("low", Math.round(units.fromF(day.lowF()))));
    }

    /** A chance as a whole percentage, {@code 40%}. */
    public static String percent(double chance) {
        return Math.round(chance * 100.0) + "%";
    }

    /**
     * The day's sky with its chance: {@code Rain 70%}, {@code Thunder 60%},
     * {@code Clear}, or {@code Clear, rain 30%} when a clear day may yet rain.
     */
    private static final Pattern NOTE = Pattern.compile(
            "^(?:Clear all day|(Rain|Snow) all day|(Rain|Snow) (until|from) ([0-9]{2}:00))(.*)$", Pattern.DOTALL);

    /**
     * A forecast note as players read it (BETA 1.1). Notes stay English
     * inside, as addons see them; an addon's planned weather after EZvac's
     * own part stays as the addon wrote it.
     */
    public static String note(String note) {
        Matcher match = NOTE.matcher(note);
        if (!match.matches()) return note;
        String own;
        if (match.group(1) != null)
            own = Lang.text(Lang.key("station.note", match.group(1) + "-all-day"));
        else if (match.group(2) != null)
            own = Lang.text(Lang.key("station.note", match.group(2) + "-" + match.group(3)),
                    Lang.arg("time", match.group(4)));
        else own = Lang.text("station.note.clear-all-day");
        return own + match.group(5);
    }

    public static String sky(Forecast.Day day, boolean snow) {
        return switch (day.sky()) {
            case THUNDER -> Lang.text("station.sky-chance", Lang.arg("sky", day.sky().displayName()), Lang.arg("chance", percent(day.thunderChance())));
            case RAIN, SNOW -> Lang.text("station.sky-chance", Lang.arg("sky", day.sky().displayName()), Lang.arg("chance", percent(day.rainChance())));
            case CLEAR -> day.rainChance() >= 0.2 ? Lang.text(snow ? "station.clear-snow" : "station.clear-rain",
                    Lang.arg("chance", percent(day.rainChance()))) : Lang.text("weather.sky.clear");
        };
    }

    /**
     * The screen's line for tomorrow, short: {@code Tmrw: Clear},
     * {@code Tmrw: Rain 40%} (a chance of it, even on a clear day) or
     * {@code Tmrw: Storm 60%}: "Thunder 100%" doesn't fit after it.
     */
    public static String tomorrow(Forecast.Day day, boolean snow) {
        String sky = day.sky() == Forecast.Sky.THUNDER ? Lang.text("station.storm", Lang.arg("chance", percent(day.thunderChance())))
                : day.sky() == Forecast.Sky.CLEAR && day.rainChance() < 0.2 ? Lang.text("weather.sky.clear")
                : Lang.text("station.sky-chance", Lang.arg("sky", Lang.text(snow ? "weather.sky.snow" : "weather.sky.rain")),
                Lang.arg("chance", percent(day.rainChance())));
        return Lang.text("station.tomorrow", Lang.arg("sky", sky));
    }

    /** {@code Today}, {@code Tomorrow}, then {@code Autumn, day 8}, or {@code In 3 days} without seasons. */
    public static String dayName(int ahead, String season, int dayOfSeason) {
        if (ahead == 0) return Lang.text("station.today");
        if (ahead == 1) return Lang.text("station.tomorrow-name");
        if (season == null) return Lang.text("station.in-days", Lang.arg("days", ahead));
        return Lang.text("station.season-day", Lang.arg("season", season), Lang.arg("day", dayOfSeason));
    }

    /** How far away a station is, {@code 120 blocks away}. */
    public static String distance(double blocks) {
        return Lang.text("station.away", Lang.arg("blocks", String.format(Locale.US, "%,d", Math.round(blocks))));
    }
}
