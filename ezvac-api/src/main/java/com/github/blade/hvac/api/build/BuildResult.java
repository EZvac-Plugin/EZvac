package com.github.blade.hvac.api.build;

import com.github.blade.hvac.api.HvacDevice;
import com.github.blade.hvac.api.Position;
import net.kyori.adventure.text.Component;

import java.util.Objects;
import java.util.Optional;

/**
 * What came of {@link EzvacBuild#create} (API 1.14).
 *
 * @param created  true when a device was made
 * @param device   the new device, when the API shows its kind (weather stations it doesn't)
 * @param position the block the player looked at, when there was one
 * @param refusal  why nothing was made, in the server's language, fit to show the player
 * @since 1.14
 */
public record BuildResult(boolean created, Optional<HvacDevice> device, Optional<Position> position,
                          Optional<Component> refusal) {
    public BuildResult {
        device = device == null ? Optional.empty() : device;
        position = position == null ? Optional.empty() : position;
        refusal = refusal == null ? Optional.empty() : refusal;
        if (!created && refusal.isEmpty()) refusal = Optional.of(Component.text("Nothing was made."));
    }

    /** A refusal: nothing was made. */
    public static BuildResult refused(Position position, Component why) {
        return new BuildResult(false, Optional.empty(), Optional.ofNullable(position), Optional.of(Objects.requireNonNull(why)));
    }
}
