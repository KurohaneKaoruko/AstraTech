package org.astratech.content.precision;

import java.util.function.IntFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.orbital.LaunchProcess;
import org.astratech.content.orbital.OrbitalContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;

/** Selection narrows a station's real inlet contract. Only the paid plan can produce an item. */
enum PrecisionAutomation {
    MANUAL(null, "manual"),
    CRYSTAL(PrecisionStation.CRYSTAL, "crystal"),
    MASK(PrecisionStation.ALIGNER, "contact_mask"),
    ARRAY(PrecisionStation.ALIGNER, "photo_array"),
    DISH(PrecisionStation.ASSEMBLY, "collector_dish"),
    SATELLITE(PrecisionStation.ASSEMBLY, "collector_satellite"),
    TRIAL(PrecisionStation.LAUNCH, "ground_test"),
    FLIGHT(PrecisionStation.LAUNCH, "launch");

    final PrecisionStation station;
    final String program;

    PrecisionAutomation(PrecisionStation station, String program) {
        this.station = station;
        this.program = program;
    }

    static PrecisionAutomation read(PrecisionStation station, String program) {
        for (var option : values()) if (option.station == station && option.program.equals(program)) return option;
        throw new IllegalArgumentException("Unknown precision program");
    }

    Component label() {
        if (this == MANUAL) return Component.translatable("precision.astratech.automation.off");
        return Component.translatable("precision.astratech.automation.selected",
                Component.translatable("precision.astratech.program." + program));
    }

    boolean accepts(int slot, ItemStack stack, IntFunction<ItemStack> current) {
        if (this == FLIGHT) return LaunchProcess.acceptsFlight(slot, stack);
        if (station == null || !station.accepts(slot, stack)) return false;
        return switch (this) {
            case CRYSTAL -> true;
            case MASK -> switch (slot) {
                case 0 -> stack.is(EngineeringComponentContent.GLASS_BLANK.get());
                case 1 -> stack.is(Items.COPPER_INGOT);
                default -> slot == 4;
            };
            case ARRAY -> switch (slot) {
                case 0 -> stack.is(PrecisionContent.LOADED_CARRIER.get());
                case 1 -> stack.is(PrecisionContent.CONTACT_MASK.get());
                case 3 -> current.apply(4).isEmpty() || !bath(stack);
                case 4 -> !bath(current.apply(3));
                default -> true;
            };
            case DISH, SATELLITE -> satellitePart(slot, stack) == (this == SATELLITE);
            case TRIAL -> slot != 0 || stack.is(EngineeringComponentContent.GLASS_COOLER.get());
            default -> false;
        };
    }

    // OpticsProcess already checked the exact lot. Only its premixed bath contains water in slot four.
    private static boolean bath(ItemStack electrolyte) {
        return ImpurityMaterials.contents(electrolyte).map(ledger -> ledger.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> lot.identity().equals(MaterialCatalog.WATER))).orElse(false);
    }

    private static boolean satellitePart(int slot, ItemStack stack) {
        return switch (slot) {
            case 0 -> stack.is(OrbitalContent.COLLECTOR_DISH.get());
            case 1 -> stack.is(PrecisionContent.PHOTO_ARRAY.get());
            case 2 -> stack.is(LowPressureSteamEngineContent.ENGINE_ITEM.get());
            case 3 -> stack.is(NativePowerContent.MECHANICAL_GENERATOR.get().asItem());
            case 4 -> stack.is(EngineeringItems.GOLD_WIRE.get());
            case 5 -> true;
            default -> false;
        };
    }

    /** Return candidates still pass the full inlet validation, including the next charge's minimum mass. */
    boolean returnsTo(int outlet, int inlet) {
        return switch (this) {
            // Only the filtered run emits two gram stacks here. Old sealed offcuts fail the silicon inlet check.
            case CRYSTAL -> outlet == 3 && inlet == 1 || (outlet == 1 || outlet == 2) && inlet == 0;
            case MASK -> outlet > 0 && inlet == 4;
            case ARRAY -> switch (outlet) {
                case 0, 1 -> false;
                case 2 -> inlet == 1;
                case 3 -> inlet == 3;
                // A recovered bath replaces both fresh salt and fresh water. Only film and copper can return too.
                default -> inlet == 2 || inlet == 5;
            };
            case DISH -> outlet > 0 && inlet >= 1 && inlet <= 3;
            case TRIAL, FLIGHT -> outlet > 0 && (inlet == 1 || inlet == 2 || this == TRIAL && inlet == 0);
            default -> false;
        };
    }

    /** Direct links carry workpieces and the empty fixture. Never send waste down an arbitrary feed. */
    int destination(int outlet, PrecisionAutomation target) {
        return switch (this) {
            case CRYSTAL -> outlet == 0 && target == ARRAY ? 0 : -1;
            case MASK -> target != ARRAY ? -1 : outlet == 0 ? 1 : outlet == 1 ? 5 : -1;
            case ARRAY -> outlet == 0 && target == SATELLITE ? 1 : outlet == 1 && target == CRYSTAL ? 2 : -1;
            case DISH -> outlet == 0 && target == SATELLITE ? 0 : -1;
            case SATELLITE -> outlet == 0 && target == FLIGHT ? 0 : -1;
            default -> -1;
        };
    }
}
