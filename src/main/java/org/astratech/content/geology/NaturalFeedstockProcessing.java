package org.astratech.content.geology;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Explicit game assays, not compositions inferred from a vanilla name, texture or common tag. */
public final class NaturalFeedstockProcessing {
    private static final Map<ResourceLocation, Feedstock> SOURCES = new LinkedHashMap<>();
    private static final long MICROGRAMS_PER_KILOGRAM = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;

    public record Feedstock(ResourceLocation item, MaterialLot lot) {
        public MaterialLedger contents() { return lot.constituents(); }
        public long massMicrograms() { return contents().totalMicrograms(); }
        public ResourceLocation recipeId() { return id("natural/" + item.getPath() + "_jaw_crushing"); }
    }

    private NaturalFeedstockProcessing() { }

    /**
     * Call after material-carrier registration: these are data-only identities carried by the original
     * vanilla items. Their liberated minerals already have batch carriers; no duplicate raw item is needed.
     */
    public static void register(IEventBus bus) {
        if (!SOURCES.isEmpty()) throw new IllegalStateException("Natural feedstocks already registered");
        MaterialLedger dirt = kilograms("silicon_dioxide", 900).plus(kilograms("kaolinite", 516))
                .plus(kilograms("iron_oxide", 84));
        MaterialLedger gravel = kilograms("silicon_dioxide", 1500).plus(kilograms("calcium_carbonate", 500));
        MaterialLedger mud = dirt.plus(kilograms("water", 306));
        add("dirt", dirt);
        add("gravel", gravel);
        add("coarse_dirt", half(dirt.plus(gravel)));
        add("mud", mud);
        add("granite", kilograms("silicon_dioxide", 900).plus(kilograms("orthoclase", 1_390))
                .plus(kilograms("kaolinite", 258)).plus(kilograms("iron_oxide", 84)));
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(NaturalFeedstockProcessing::recipes));
    }

    public static List<Feedstock> feedstocks() { return List.copyOf(SOURCES.values()); }

    public static void hint(ItemStack stack, List<Component> tooltip) {
        if (SOURCES.containsKey(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                && MaterialProfiles.isUnmodifiedFeed(stack)) {
            tooltip.add(Component.translatable("tooltip.astratech.natural.processing")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    private static MaterialLedger kilograms(String phase, long mass) {
        return MineralDeposits.amount(phase, Math.multiplyExact(mass, MICROGRAMS_PER_KILOGRAM));
    }

    private static MaterialLedger half(MaterialLedger source) {
        var terms = new LinkedHashMap<MaterialLot, Long>();
        source.amountsMicrograms().forEach((lot, mass) -> {
            if (mass % 2 != 0) throw new IllegalArgumentException("Coarse dirt assay must halve exactly");
            terms.put(lot, mass / 2);
        });
        return MaterialLedger.of(terms);
    }

    private static void add(String path, MaterialLedger contents) {
        ResourceLocation item = ResourceLocation.withDefaultNamespace(path);
        MaterialIdentity identity = MaterialDefinitions.identity("natural_" + path, MaterialKind.MIXTURE, "calibrated");
        MaterialDefinitions.registerFixedMixture(identity, contents);
        MaterialLot lot = MaterialDefinitions.defaultLot(identity).orElseThrow();
        MaterialProfiles.registerIdentity(item.toString(), lot, contents.totalMicrograms());
        SOURCES.put(item, new Feedstock(item, lot));
    }

    private static void recipes() {
        for (Feedstock source : SOURCES.values()) {
            ItemStack feed = new ItemStack(BuiltInRegistries.ITEM.getOptional(source.item()).orElseThrow());
            var input = MaterialLedger.of(source.lot(), source.massMicrograms());
            var output = source.contents();
            var definition = new MaterialProcessDefinition(source.recipeId(), input, List.of(output),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, JawCrusherBlockEntity.STROKES_PER_BATCH);
            MineralProcessingContent.registerRecipe(new MineralProcessingRecipe(source.recipeId(), definition,
                    feed, List.of(ImpurityMaterials.create(output))));
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
