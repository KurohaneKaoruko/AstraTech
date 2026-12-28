package org.astratech.content.primitive;

import java.util.Map;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Explicit structural gameplay portions. None of these estimates grants an industrial refining identity. */
public final class PrimitiveStoneMaterials {
    private PrimitiveStoneMaterials() { }

    static MaterialComposition flakes() {
        return scaleExactly(MaterialProfiles.require(new ItemStack(Items.GRAVEL)), 8);
    }

    public static void register() {
        // Use the already-registered gravel composition exactly, but do not replace its natural
        // process lot or give any worked stone an industrial refining identity.
        var gravel = MaterialProfiles.require(new ItemStack(Items.GRAVEL));
        var knappingCore = scaleExactly(gravel, 4);
        var edge = flakes();
        MaterialProfiles.registerItem("astratech:knapping_core", knappingCore);
        MaterialProfiles.registerItem("astratech:stone_cutting_edge", edge);
        MaterialProfiles.registerItem("astratech:stone_flakes", edge);
        // One dry stem-fibre portion uses a 16.2 g cellulose gameplay unit, not a natural-purity claim.
        var fibre = new MaterialComposition(Map.of("carbon", 7_200_000L, "hydrogen", 1_000_000L, "oxygen", 8_000_000L));
        MaterialProfiles.registerItem("astratech:plant_fibre", fibre);
        MaterialProfiles.registerItem("astratech:plant_cord", fibre.times(3));
        var handle = fibre.times(3).plus(MaterialProfiles.require(new ItemStack(Items.STICK)));
        MaterialProfiles.registerItem("astratech:stone_mining_hammer", knappingCore.plus(handle));
        MaterialProfiles.registerItem("astratech:copper_mining_hammer", MaterialProfiles.require(new ItemStack(Items.COPPER_INGOT)).plus(handle));
        MaterialProfiles.registerItem("astratech:iron_forging_hammer",
                MaterialProfiles.require(new ItemStack(Items.IRON_INGOT)).plus(handle));
        MaterialProfiles.registerItem("astratech:bronze_mining_pick",
                TinBronzeMaterials.bronze(TinBronzeMaterials.BRONZE_ROD_MICROGRAMS).elementalComposition().plus(handle));
        MaterialProfiles.registerItem("astratech:hafted_stone_axe", edge.plus(fibre.times(3))
                .plus(MaterialProfiles.require(new ItemStack(Items.STICK))));
    }

    private static MaterialComposition scaleExactly(MaterialComposition source, long divisor) {
        var result = new java.util.LinkedHashMap<String, Long>();
        source.elements().forEach((element, mass) -> {
            if (mass % divisor != 0) {
                throw new IllegalStateException("Primitive stone portion must preserve integer micrograms for " + element);
            }
            result.put(element, mass / divisor);
        });
        return new MaterialComposition(result);
    }
}
