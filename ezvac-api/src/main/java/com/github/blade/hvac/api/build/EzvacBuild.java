package com.github.blade.hvac.api.build;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * Building devices for a player on a plugin's behalf (API 1.14, EZvac BETA
 * 1.2): what {@code /hvac create} does, without the {@code ezvac.admin}
 * permission. A survival addon checks its own rules (research, parts, money)
 * and then builds through this.
 *
 * <p><b>EZvac checks no permission.</b> It checks everything else, exactly as
 * the command does: the player must look at the right block, the build must
 * be complete, the device kind must be switched on. Main thread.
 *
 * <pre>{@code
 * EzvacBuild build = EzvacApi.get().build(myPlugin);
 * BuildResult result = build.create(player, List.of("heatpump", "t2"));
 * if (result.created()) takeParts(player);
 * else player.sendMessage(result.refusal().orElseThrow());
 * }</pre>
 *
 * @since 1.14
 */
public interface EzvacBuild {
    /** The plugin this builder belongs to. */
    Plugin plugin();

    /**
     * Creates a device where the player looks, as {@code /hvac create <args>}
     * would: {@code args} are the words after {@code create}, such as
     * {@code ["heatpump", "t2"]} or {@code ["thermostat", "Home", "70"]}.
     * EZvac's usual messages (made, linked, hints) go to the player; a refusal
     * doesn't, it comes back in the result for the plugin to show.
     */
    BuildResult create(Player player, List<String> args);
}
