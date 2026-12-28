package org.astratech.content.geology.ores;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.material.*;
import org.astratech.registry.MaterialBlocks;

/** Explicit host assemblages. Ore, broken rock and separated phases have different identities. */
public final class MineralDeposits {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MineralPlantEntity>> PLANT = ENTITIES.register(
            "mineral_plant", () -> BlockEntityType.Builder.of(MineralPlantEntity::new,
                    MaterialBlocks.RESIDUE_SORTING_BENCH.get(), MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get()).build(null));
    public static final MaterialIdentity TAILINGS = mixture("mineral_tailings", "process");
    static final MaterialIdentity IMPORT = mixture("assayed_mineral", "run_of_mine");
    private static final Map<String, MaterialIdentity> PHASES = new LinkedHashMap<>();
    private static final Map<String, Deposit> ORES = new LinkedHashMap<>();
    private static final Map<MaterialIdentity, Deposit> BROKEN = new LinkedHashMap<>();
    private static final Map<String, DeferredBlock<Block>> REGISTERED = new LinkedHashMap<>();

    private MineralDeposits() { }

    private record Catalogue(Map<String, MineralChemistry> compounds, List<Deposit> deposits,
                             List<MineralProcesses.Reaction> reactions, Map<String, Map<String, Long>> assemblages) { }

    public record Deposit(String key, String material, String formula, String environment, String method,
                          long targetMass, String gangue, long gangueMass, int recovery, int minY, int maxY) {
        public String block() { return key + "_ore"; }
        public MaterialIdentity ore() { return mixture(block(), "run_of_mine"); }
        public MaterialIdentity crushed() { return mixture("crushed_" + block(), "crushed"); }
        public MaterialLedger minerals() { return amount(material, targetMass).plus(amount(gangue, gangueMass)); }
        public ItemStack stack() { return REGISTERED.get(block()).toStack(); }
        public String grade() {
            return BigDecimal.valueOf(targetMass).movePointRight(2)
                    .divide(BigDecimal.valueOf(targetMass + gangueMass), 5, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        }
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, path); }
    static MaterialIdentity mixture(String path, String grade) { return MaterialDefinitions.identity(path, MaterialKind.MIXTURE, grade); }
    public static List<Deposit> deposits() { return List.copyOf(ORES.values()); }
    static Deposit broken(MaterialIdentity identity) { return BROKEN.get(identity); }
    static Deposit deposit(String block) { return ORES.get(block); }
    public static MaterialIdentity phase(String key) {
        return Objects.requireNonNull(PHASES.get(key), "Missing mineral phase " + key);
    }

    public static MaterialLedger amount(String key, long mass) {
        return MaterialLedger.of(MaterialDefinitions.defaultLot(phase(key)).orElseThrow(), mass);
    }

    static MaterialLedger enclose(MaterialIdentity root, MaterialLedger children) {
        return MaterialLedger.of(MaterialLot.mixture(root, children), children.totalMicrograms());
    }

    private static Catalogue read() {
        var file = AstraTech.class.getResourceAsStream("/assets/astratech/geology/minerals.json");
        try (var reader = new InputStreamReader(Objects.requireNonNull(file), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Catalogue.class);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read mineral definitions", failure);
        }
    }

    public static void register(IEventBus bus) {
        Catalogue data = read();
        data.compounds().forEach((key, value) -> value.register(key));
        for (var identity : MaterialDefinitions.all()) {
            if (identity.kind() != MaterialKind.MIXTURE) PHASES.put(identity.materialId().getPath(), identity);
        }
        if (data.assemblages() != null) data.assemblages().forEach((key, terms) -> {
            var children = MaterialLedger.EMPTY;
            for (var term : terms.entrySet()) children = children.plus(amount(term.getKey(), term.getValue()));
            var identity = mixture(key, "assayed");
            MaterialDefinitions.registerFixedMixture(identity, children);
            PHASES.put(key, identity);
        });
        MaterialDefinitions.registerMixture(TAILINGS);
        MaterialDefinitions.registerMixture(IMPORT);
        data.deposits().forEach(MineralDeposits::registerOre);
        data.reactions().forEach(MineralProcesses::register);
        // Sorter: 2 iron plates, 2 copper wires, 2 iron ingots and 1 iron rod.
        long iron = MaterialProfiles.IRON_INGOT_MICROGRAMS;
        long wirePair = MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4;
        MaterialProfiles.registerItem(id("residue_sorting_bench").toString(), new MaterialComposition(
                Map.of("iron", iron * 3 + iron / 4, "copper", wirePair)));
        // Two kiln-brick blocks, three iron ingots and two copper wires.
        MaterialProfiles.registerItem(id("malachite_calciner_controller").toString(), new MaterialComposition(
                Map.of("iron", iron * 3, "copper", wirePair, "aluminium", 432_000_000_000L,
                        "silicon", 1_960_000_000_000L, "oxygen", 2_624_000_000_000L)));
        FEATURES.register("mineral_lode", MineralLodeFeature::new);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        FEATURES.register(bus);
        ENTITIES.register(bus);
        bus.addListener(MineralDeposits::capabilities);
        bus.addListener(MineralDeposits::creative);
        bus.addListener((net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent event) -> event.enqueueWork(MineralDeposits::crushing));
        MineralImports.register(bus);
    }

    private static void registerOre(Deposit rock) {
        if (rock.targetMass <= 0 || rock.gangueMass <= 0 || rock.recovery <= 0 || rock.recovery >= 100
                || rock.minY > rock.maxY || rock.material.equals(rock.gangue) || ORES.putIfAbsent(rock.block(), rock) != null) {
            throw new IllegalArgumentException("Invalid mineral deposit " + rock.key);
        }
        MaterialLedger children = rock.minerals();
        MaterialDefinitions.registerFixedMixture(rock.ore(), children);
        MaterialDefinitions.registerFixedMixture(rock.crushed(), children);
        BROKEN.put(rock.crushed(), rock);
        MaterialProfiles.registerIdentity(id(rock.block()).toString(), MaterialLot.mixture(rock.ore(), children), children.totalMicrograms());
        var block = BLOCKS.registerSimpleBlock(rock.block(), BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                .strength(rock.environment.equals("placer") ? 1.2F : 3.0F, 4.0F).requiresCorrectToolForDrops());
        REGISTERED.put(rock.block(), block);
        ITEMS.registerSimpleBlockItem(block);
    }

    private static void crushing() {
        for (var rock : ORES.values()) {
            var output = enclose(rock.crushed(), rock.minerals());
            MineralProcessingContent.registerRecipe(MineralProcesses.crushing(id(rock.block() + "_jaw_crushing"),
                    rock.stack(), List.of(output)));
        }
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, PLANT, (plant, side) -> plant.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, PLANT, (plant, side) -> plant.power());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (id("main").equals(event.getTabKey().location())) REGISTERED.values().forEach(block -> event.accept(block.get()));
    }

    public static void addConcentrates(CreativeModeTab.Output output) {
        for (var rock : ORES.values()) {
            var target = phase(rock.material);
            if (target.kind() != MaterialKind.COMPOUND || List.of(MaterialCatalog.GYPSUM, MaterialCatalog.COPPER_OXIDE,
                    MaterialCatalog.ALUMINIUM_OXIDE, MaterialCatalog.MALACHITE).contains(target)) continue;
            output.accept(ImpurityMaterials.create(amount(rock.material, rock.targetMass)));
        }
    }

    static Component method(String name) { return Component.translatable("mineral.astratech.method." + name); }
    public static void hint(ItemStack stack, List<Component> lines) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!key.getNamespace().equals(AstraTech.MOD_ID)) {
            MineralImports.hint(stack, lines);
            return;
        }
        Deposit rock = ORES.get(key.getPath());
        if (rock != null) {
            lines.add(Component.translatable("mineral.astratech.assay", rock.formula, rock.grade(),
                    MaterialNames.material(phase(rock.gangue))).withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable("mineral.astratech.where", Component.translatable(
                    "mineral.astratech.host." + rock.environment), rock.minY, rock.maxY).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("mineral.astratech.crush", method(rock.method)).withStyle(ChatFormatting.GOLD));
        } else if (stack.getItem() instanceof MaterialForms.BatchItem batch && batch.identity() != null) {
            MineralProcesses.hint(batch.identity(), lines);
            if (batch.identity().equals(TAILINGS)) {
                var recovery = CupriteTailings.read(stack, MineralProcesses.read(stack));
                if (recovery != null) {
                    lines.add(Component.translatable("mineral.astratech.scavenge", recovery.ticks()).withStyle(ChatFormatting.GOLD));
                }
            }
        }
    }
}
