package com.github.blade.hvac.integration.api;

import com.github.blade.hvac.api.Position;
import com.github.blade.hvac.api.build.BuildResult;
import com.github.blade.hvac.api.control.ControlSource;
import com.github.blade.hvac.api.event.DeviceLinkEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** API 1.14 (EZvac BETA 1.2): what addons need to let players build in survival. */
class AddonBuildApiTest {
    private static final Position SPOT = new Position(UUID.randomUUID(), 1, 64, 2);

    @Test
    void aRefusalAlwaysSaysWhy() {
        BuildResult refused = BuildResult.refused(SPOT, Component.text("Look at a sign."));
        assertFalse(refused.created());
        assertEquals(Optional.of(Component.text("Look at a sign.")), refused.refusal());
        assertEquals(Optional.of(SPOT), refused.position());
        BuildResult bare = new BuildResult(false, null, null, null);
        assertTrue(bare.refusal().isPresent(), "a refusal without words still gets some");
    }

    @Test
    void aBuildThatWorkedHasNoRefusal() {
        BuildResult made = new BuildResult(true, Optional.empty(), Optional.of(SPOT), Optional.empty());
        assertTrue(made.created());
        assertTrue(made.refusal().isEmpty());
    }

    @Test
    void menusAreTheirOwnOrigin() {
        assertTrue(Arrays.asList(ControlSource.Origin.values()).contains(ControlSource.Origin.MENU));
        // Older addons switch over API and SCREEN: those stay first, in order.
        assertEquals(ControlSource.Origin.API, ControlSource.Origin.values()[0]);
        assertEquals(ControlSource.Origin.SCREEN, ControlSource.Origin.values()[1]);
    }

    @Test
    void cancellingALinkDeniesItAndUncancellingRestoresTheDefault() {
        DeviceLinkEvent event = linkEvent();
        assertEquals(Event.Result.DEFAULT, event.getResult(), "EZvac's own rule until a plugin says otherwise");
        assertFalse(event.isCancelled());
        event.setCancelled(true);
        assertEquals(Event.Result.DENY, event.getResult());
        assertTrue(event.isCancelled());
        event.setCancelled(false);
        assertEquals(Event.Result.DEFAULT, event.getResult());
        event.setResult(Event.Result.ALLOW);
        assertFalse(event.isCancelled());
        event.setCancelled(false);
        assertEquals(Event.Result.ALLOW, event.getResult(), "uncancelling never undoes an allow");
    }

    private static DeviceLinkEvent linkEvent() {
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> method.getName().equals("hashCode") ? 1 : null);
        // A real ItemStack needs a running server; the event only carries the tool.
        @SuppressWarnings("deprecation") ItemStack tool = new ItemStack() { };
        return new DeviceLinkEvent(player, tool, DeviceLinkEvent.Action.LINK, SPOT, Material.IRON_TRAPDOOR,
                Optional.empty(), Optional.empty(), false);
    }
}
