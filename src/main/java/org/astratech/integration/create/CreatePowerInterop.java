package org.astratech.integration.create;

import java.util.Objects;
import net.minecraftforge.fml.ModList;

/**
 * Optional, Create-independent transfer policy for wiring AstraTech power to a kinetic backend.
 *
 * <p>This class deliberately does not link to Create classes or claim a particular Create kinetic API.
 * A machine integration supplies the available values, applies the returned transfer, and must map
 * Create's actual speed/stress behavior to the configured ratio. Treat an empty transfer as a no-op
 * and continue the machine's ordinary processing path. Until a verified kinetic backend is wired,
 * callers can leave this adapter unused and their normal machine behavior is unaffected.</p>
 */
public final class CreatePowerInterop {
    public static final String CREATE_MOD_ID = "create";

    private CreatePowerInterop() {
    }

    /** Returns false when Create is absent or the optional loader lookup is unavailable. */
    public static boolean isCreateLoaded() {
        try {
            return ModList.get().isLoaded(CREATE_MOD_ID);
        } catch (RuntimeException | LinkageError unavailableLoader) {
            return false;
        }
    }

    /**
     * Plans one bounded transfer. Energy is measured in FE; stress is an integration-defined amount
     * per tick supplied by the kinetic backend. {@code availableEnergy} means source FE in the
     * power-to-stress direction, and free FE receiving capacity in the reverse direction. In the
     * reverse direction, {@code availableStress} must be work the backend can actually extract,
     * rather than network stress capacity treated as a consumable.
     *
     * <p>The method is safe to call without Create: it then returns an empty transfer.</p>
     */
    public static Transfer plan(Config config, long availableEnergy, double availableStress) {
        Objects.requireNonNull(config, "config");
        if (!isCreateLoaded() || availableEnergy <= 0 || !Double.isFinite(availableStress)
                && config.direction() == Direction.CREATE_STRESS_TO_POWER) {
            return Transfer.none(config.direction());
        }

        long energyLimit = Math.min(availableEnergy, config.maxEnergyPerTick());
        if (energyLimit <= 0 || config.maxStressPerTick() <= 0) {
            return Transfer.none(config.direction());
        }

        if (config.direction() == Direction.POWER_TO_CREATE_STRESS) {
            double possibleStress = energyLimit * config.stressPerEnergy();
            double stress = Math.min(possibleStress, config.maxStressPerTick());
            if (stress < possibleStress) {
                energyLimit = Math.min(energyLimit, (long) Math.floor(stress / config.stressPerEnergy()));
                stress = energyLimit * config.stressPerEnergy();
            }
            return energyLimit <= 0 || stress <= 0
                    ? Transfer.none(config.direction())
                    : new Transfer(config.direction(), energyLimit, stress);
        }

        double stressLimit = Math.min(Math.max(0, availableStress), config.maxStressPerTick());
        stressLimit = Math.min(stressLimit, energyLimit * config.stressPerEnergy());
        long producedEnergy = Math.min(energyLimit,
                (long) Math.floor(stressLimit / config.stressPerEnergy()));
        double transferredStress = producedEnergy * config.stressPerEnergy();
        return producedEnergy <= 0 || transferredStress <= 0
                ? Transfer.none(config.direction())
                : new Transfer(config.direction(), producedEnergy, transferredStress);
    }

    public enum Direction {
        /** Consume FE and offer the equivalent configured stress/work amount to a kinetic backend. */
        POWER_TO_CREATE_STRESS,
        /** Consume available kinetic work and produce the equivalent configured FE amount. */
        CREATE_STRESS_TO_POWER
    }

    /**
     * Per-machine conversion settings. {@code stressPerEnergy} is the calibrated stress/work amount
     * per FE; both limits are per tick. Set either limit to zero to disable transfers in that instance.
     */
    public record Config(Direction direction, double stressPerEnergy,
                         long maxEnergyPerTick, double maxStressPerTick) {
        public Config {
            Objects.requireNonNull(direction, "direction");
            if (!Double.isFinite(stressPerEnergy) || stressPerEnergy <= 0) {
                throw new IllegalArgumentException("stressPerEnergy must be finite and greater than zero");
            }
            if (maxEnergyPerTick < 0) {
                throw new IllegalArgumentException("maxEnergyPerTick cannot be negative");
            }
            if (!Double.isFinite(maxStressPerTick) || maxStressPerTick < 0) {
                throw new IllegalArgumentException("maxStressPerTick must be finite and non-negative");
            }
        }

        public static Config powerToStress(double stressPerEnergy,
                                           long maxEnergyPerTick, double maxStressPerTick) {
            return new Config(Direction.POWER_TO_CREATE_STRESS, stressPerEnergy,
                    maxEnergyPerTick, maxStressPerTick);
        }

        public static Config stressToPower(double stressPerEnergy,
                                           long maxEnergyPerTick, double maxStressPerTick) {
            return new Config(Direction.CREATE_STRESS_TO_POWER, stressPerEnergy,
                    maxEnergyPerTick, maxStressPerTick);
        }
    }

    /** Amounts to apply on each side for the selected direction; zero amounts mean no transfer. */
    public record Transfer(Direction direction, long energy, double stress) {
        public Transfer {
            Objects.requireNonNull(direction, "direction");
            if (energy < 0 || !Double.isFinite(stress) || stress < 0) {
                throw new IllegalArgumentException("Transfer amounts must be finite and non-negative");
            }
        }

        public static Transfer none(Direction direction) {
            return new Transfer(direction, 0, 0);
        }

        public boolean isEmpty() {
            return energy == 0 || stress == 0;
        }
    }
}
