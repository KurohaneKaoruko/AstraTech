package org.astratech.content.geology.ores;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.uraniumfuel.UraniumFuelMaterials;
import org.astratech.material.*;
import static org.astratech.content.geology.ores.MineralDeposits.*;

/** Shared tags select built-in, form-specific game assays; item names and mod IDs are irrelevant. */
public final class MineralImports {
    private static List<Assay> rules = List.of();
    private static volatile Map<Item, Binding> active = Map.of();
    private static volatile Set<Item> conflicts = Set.of();

    private MineralImports() { }

    private record Assay(String mineral, String element, String form, int parts, int units,
                         long micrograms, int priority, List<String> tags) { }
    private record Binding(Assay assay, MaterialLedger input, MineralProcessingRecipe recipe) { }

    static void register(IEventBus bus) {
        var file = MineralImports.class.getResourceAsStream("/assets/astratech/geology/mineral_tags.json");
        try (var reader = new InputStreamReader(Objects.requireNonNull(file), StandardCharsets.UTF_8)) {
            rules = List.of(new Gson().fromJson(reader, Assay[].class));
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot read built-in mineral tag contracts", error);
        }
        for (var rule : rules) {
            if (rule.tags == null || rule.tags.isEmpty() || rule.priority < 0) throw new IllegalArgumentException("Invalid mineral tag contract");
            for (String name : rule.tags) {
                if (!ResourceLocation.parse(name).getNamespace().equals("c")) throw new IllegalArgumentException("Expected a common material tag: " + name);
            }
        }
        MinecraftForge.EVENT_BUS.addListener((TagsUpdatedEvent event) -> {
            if (event.shouldUpdateStaticData()) refresh();
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> clear());
    }

    static void clear() { active = Map.of(); conflicts = Set.of(); }

    private static void refresh() {
        var selected = new LinkedHashMap<Item, Assay>();
        var ambiguous = new HashSet<Item>();
        // Stronger phase/grade tags supersede generic metal-ore contracts regardless of rule order.
        for (var rule : rules.stream().sorted(Comparator.comparingInt(Assay::priority)).toList()) {
            products(rule);
            for (String name : rule.tags) {
                var tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(name));
                BuiltInRegistries.ITEM.getTag(tag).ifPresent(holders -> holders.forEach(holder -> {
                    Item item = holder.value();
                    var old = selected.get(item);
                    if (old == null || old.priority < rule.priority) {
                        selected.put(item, rule);
                        ambiguous.remove(item);
                    } else if (!sameAssay(old, rule)) ambiguous.add(item);
                }));
            }
        }
        var next = new LinkedHashMap<Item, Binding>();
        selected.forEach((item, rule) -> {
            if (ambiguous.contains(item)) return;
            var name = BuiltInRegistries.ITEM.getKey(item);
            if (name.getNamespace().equals("astratech") || name.getNamespace().equals("minecraft")) return;
            ItemStack stack = new ItemStack(item);
            if (item == Items.AIR || stack.isDamageableItem() || !MaterialProfiles.isUnmodifiedFeed(stack)) return;
            if (!active.containsKey(item) && MaterialProfiles.find(stack).isPresent()) return;
            var outputs = products(rule);
            var content = MaterialLedger.EMPTY;
            for (var product : outputs) {
                var lot = MineralProcesses.single(product);
                content = content.plus(lot.identity().kind() == MaterialKind.MIXTURE ? lot.constituents() : product);
            }
            MaterialLedger input = outputs.size() == 1 && !rule.form.equals("ore")
                    ? outputs.get(0) : enclose(IMPORT, content);
            var recipe = MineralProcessingRecipe.imported(id("import/" + name.getNamespace() + "/" + name.getPath()), stack, input, outputs);
            next.put(item, new Binding(rule, input, recipe));
        });
        active = Map.copyOf(next);
        conflicts = Set.copyOf(ambiguous);
        com.mojang.logging.LogUtils.getLogger().info("AstraTech common mineral tags: {} accepted items, {} ambiguous items", active.size(), conflicts.size());
    }

    /** Recover the primary target only for native ore or a built-in assayed ore fraction. */
    static long oreTargetForGangue(Deposit rock, long gangue) {
        if (gangue == rock.gangueMass()) return rock.targetMass();
        if (gangue <= 0 || gangue > rock.gangueMass()) return 0;
        for (var rule : rules) {
            if (!"ore".equals(rule.form) || !rock.key().equals(rule.mineral)) continue;
            long host = Math.multiplyExact(rock.gangueMass(), rule.units);
            long ore = Math.multiplyExact(rock.targetMass(), rule.units);
            if (host % rule.parts == 0 && host / rule.parts == gangue && ore % rule.parts == 0) return ore / rule.parts;
        }
        return 0;
    }

    private static boolean sameAssay(Assay a, Assay b) {
        return Objects.equals(a.mineral, b.mineral) && Objects.equals(a.element, b.element)
                && Objects.equals(a.form, b.form) && a.parts == b.parts && a.units == b.units && a.micrograms == b.micrograms;
    }

    private static List<MaterialLedger> products(Assay spec) {
        if (spec.element != null) {
            if (!"mineral".equals(spec.form) || spec.mineral != null || spec.micrograms <= 0 || spec.parts != 0 || spec.units != 0) {
                throw new IllegalArgumentException("Invalid elemental tag contract");
            }
            return List.of(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(spec.element)), spec.micrograms));
        }
        var deposit = deposit(spec.mineral + "_ore");
        if ("mineral".equals(spec.form)) {
            if (spec.parts != 0 || spec.units != 0 || spec.micrograms <= 0) throw new IllegalArgumentException(spec.mineral);
            String material = deposit != null ? deposit.material() : switch (spec.mineral) {
                case "quartz" -> "silicon_dioxide";
                case "calcite" -> "calcium_carbonate";
                case "halite" -> "sodium_chloride";
                case "hematite" -> "iron_oxide";
                case "cassiterite" -> "cassiterite";
                case "uraninite" -> "uranium_dioxide";
                default -> throw new IllegalArgumentException("Unknown mineral " + spec.mineral);
            };
            if (material.equals("uranium_dioxide")) {
                return List.of(MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.URANIUM_DIOXIDE), spec.micrograms));
            }
            return List.of(amount(material, spec.micrograms));
        }
        if (!"ore".equals(spec.form) || spec.parts < 1 || spec.parts > 1000 || spec.units <= 0 || spec.units > spec.parts || spec.micrograms != 0) {
            throw new IllegalArgumentException("Invalid ore fraction " + spec.mineral);
        }
        if (deposit != null) {
            var crushed = enclose(deposit.crushed(), deposit.minerals().times(spec.units).divideExact(spec.parts));
            if (MineralProcesses.sort(ImpurityMaterials.create(crushed)) == null) throw new IllegalArgumentException("Unsortable " + spec.mineral);
            return List.of(crushed);
        }
        if (spec.units != 1) throw new IllegalArgumentException("Dedicated route needs one complete batch");
        return switch (spec.mineral) {
            case "quartz" -> split(GeologyMaterials.quartzOreSourceBatch().childLedger(1), spec.parts);
            case "hematite" -> split(SteelMaterials.source().childLedger(1), spec.parts);
            case "halite" -> List.of(BrineSeparationMaterials.crushedHalite(GeologyMaterials.haliteOreSourceBatch().childLedger(1).divideExact(spec.parts)));
            case "cassiterite" -> List.of(whole(TinBeneficiationMaterials.crushedLedger(), spec.parts));
            case "uraninite" -> List.of(whole(UraniumFuelMaterials.crushedLedger(), spec.parts));
            default -> throw new IllegalArgumentException("No geological assay for " + spec.mineral);
        };
    }

    private static MaterialLedger whole(MaterialLedger lot, int parts) {
        if (parts != 1) throw new IllegalArgumentException("Gravity processing requires a complete batch");
        return lot;
    }

    private static List<MaterialLedger> split(MaterialLedger children, int parts) {
        return children.divideExact(parts).amountsMicrograms().entrySet().stream().map(e -> MaterialLedger.of(e.getKey(), e.getValue())).toList();
    }

    private static Binding binding(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize()
                && MaterialProfiles.isUnmodifiedFeed(stack) ? active.get(stack.getItem()) : null;
    }

    public static Optional<MaterialLot> lot(ItemStack stack) {
        var binding = binding(stack);
        return binding == null ? Optional.empty() : Optional.of(MineralProcesses.single(binding.input));
    }

    public static Optional<MaterialComposition> composition(ItemStack stack) {
        var binding = binding(stack);
        return binding == null ? Optional.empty() : Optional.of(binding.input.elementalComposition());
    }

    public static Optional<MineralProcessingRecipe> recipe(ItemStack stack) {
        var binding = binding(stack);
        return binding != null && binding.recipe.matches(stack) ? Optional.of(binding.recipe) : Optional.empty();
    }

    public static Set<Item> items() { return active.keySet(); }
    public static Set<Item> ambiguousItems() { return conflicts; }

    static void hint(ItemStack stack, List<Component> lines) {
        var binding = binding(stack);
        if (binding == null) return;
        var assay = binding.assay;
        Component name = assay.element != null ? MaterialNames.material(MaterialDefinitions.pureElement(assay.element))
                : Component.translatable("mineral.astratech.name." + assay.mineral);
        lines.add(Component.translatable("mineral.astratech.import", name).withStyle(ChatFormatting.GOLD));
    }
}
