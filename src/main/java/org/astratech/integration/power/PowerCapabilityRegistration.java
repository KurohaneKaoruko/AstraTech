package org.astratech.integration.power;

import java.util.Objects;
import java.util.function.Function;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.energy.IEnergyStorage;

/**
 * Small registration helper for an owning mod capability-registration hook.
 * Call it from the existing {@link RegisterCapabilitiesEvent} listener for
 * each machine type that exposes a {@link PowerWorkPort}.
 */
public final class PowerCapabilityRegistration {
    private PowerCapabilityRegistration() {
    }

    public static <T extends BlockEntity> void registerBlockEntity(
            RegisterCapabilitiesEvent event,
            BlockEntityType<T> type,
            Function<? super T, ? extends PowerWorkPort> powerPort) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(powerPort, "powerPort");
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, type,
                (entity, side) -> energyStorage(powerPort.apply(entity)));
    }

    public static IEnergyStorage energyStorage(PowerWorkPort powerPort) {
        return powerPort == null ? null : new PowerEnergyStorage(powerPort);
    }
}
