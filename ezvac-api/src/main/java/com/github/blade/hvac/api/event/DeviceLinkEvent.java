package com.github.blade.hvac.api.event;

import com.github.blade.hvac.api.EzvacLinkTool;
import com.github.blade.hvac.api.HvacDevice;
import com.github.blade.hvac.api.Position;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to use the link tool (API 1.14, EZvac BETA 1.2): to
 * select a thermostat or sensor hub, link a device or sensor, or unlink. Fired
 * before anything changes, for every click with the tool, by anyone.
 *
 * <p>What happens is up to the {@link #getResult() result}:
 * <ul>
 *   <li>{@link Result#DEFAULT} (as it starts): EZvac's own rule, which lets
 *       only players with {@code ezvac.admin} use the tool;</li>
 *   <li>{@link Result#ALLOW}: the player may, even without {@code ezvac.admin}
 *       (a survival addon letting owners link their own machines);</li>
 *   <li>{@link Result#DENY}, or cancelling: nobody may, not even an admin.
 *       The plugin that denies tells the player why.</li>
 * </ul>
 * Main thread.
 *
 * @since 1.14
 */
public final class DeviceLinkEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    /** What the click would do. New actions may come in later versions: a switch needs a default branch. */
    public enum Action {
        /** Select a thermostat, and so its system, to link devices to. */
        SELECT_THERMOSTAT,
        /** Sneak-click a thermostat: take it off its system (the system stays, headless). */
        DETACH_THERMOSTAT,
        /** Select a sensor hub, to link sensors to. */
        SELECT_HUB,
        /** Link a device (equipment, a vent, a settings panel, an RPM monitor...) to the selected system. */
        LINK,
        /** Link a sensor to the selected hub, or with a sneak-click unlink it. */
        LINK_SENSOR,
        /** Sneak-click: unlink the device clicked. */
        UNLINK
    }

    private final Player player;
    private final ItemStack tool;
    private final Action action;
    private final Position target;
    private final Material blockType;
    private final Optional<HvacDevice> device;
    private final Optional<EzvacLinkTool.LinkSelection> selection;
    private final boolean sneaking;
    private Result result = Result.DEFAULT;

    public DeviceLinkEvent(Player player, ItemStack tool, Action action, Position target, Material blockType,
                           Optional<HvacDevice> device, Optional<EzvacLinkTool.LinkSelection> selection,
                           boolean sneaking) {
        this.player = Objects.requireNonNull(player, "player");
        this.tool = Objects.requireNonNull(tool, "tool");
        this.action = Objects.requireNonNull(action, "action");
        this.target = Objects.requireNonNull(target, "target");
        this.blockType = Objects.requireNonNull(blockType, "blockType");
        this.device = device == null ? Optional.empty() : device;
        this.selection = selection == null ? Optional.empty() : selection;
        this.sneaking = sneaking;
    }

    public Player getPlayer() { return player; }

    /** The link tool in the player's hand (a VacInspire-style addon reads its own tier from it). */
    public ItemStack getTool() { return tool; }

    public Action getAction() { return action; }

    /** The block clicked. */
    public Position getTarget() { return target; }

    /** What the clicked block is (a trapdoor about to become a vent has no device yet). */
    public Material getBlockType() { return blockType; }

    /** The device already at the clicked block, if the API shows one there. */
    public Optional<HvacDevice> getDevice() { return device; }

    /** What the tool has selected before this click. */
    public Optional<EzvacLinkTool.LinkSelection> getSelection() { return selection; }

    public boolean isSneaking() { return sneaking; }

    public Result getResult() { return result; }

    public void setResult(Result result) { this.result = Objects.requireNonNull(result, "result"); }

    @Override
    public boolean isCancelled() { return result == Result.DENY; }

    @Override
    public void setCancelled(boolean cancel) {
        if (cancel) result = Result.DENY;
        else if (result == Result.DENY) result = Result.DEFAULT;
    }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }

    public static HandlerList getHandlerList() { return HANDLERS; }
}
