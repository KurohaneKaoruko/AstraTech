package org.astratech.content.geology.ores;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit.Rule;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.*;
import static org.astratech.content.geology.ores.MineralDeposits.*;

/** Quantities are integer micrograms. Only the explicitly listed phase may enter each reaction. */
public final class MineralProcesses {
    private static final Map<MaterialIdentity, List<Reaction>> REACTIONS = new LinkedHashMap<>();

    private MineralProcesses() { }

    public record Reaction(String method, int ticks, String feed, Map<String, Long> inputs, Map<String, Long> outputs) {
        public String reagent() {
            return inputs.keySet().stream().filter(key -> !key.equals(feed)).findFirst().orElse("");
        }
    }

    public record Plan(String method, int ticks, MaterialProcessDefinition definition, List<ItemStack> products) {
        public Plan { products = products.stream().map(ItemStack::copy).toList(); }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
    }

    public static List<Reaction> reactions() { return REACTIONS.values().stream().flatMap(List::stream).toList(); }

    public static List<Reaction> options(ItemStack stack) {
        var lot = single(read(stack));
        return lot == null ? List.of() : List.copyOf(REACTIONS.getOrDefault(lot.identity(), List.of()));
    }

    static void register(Reaction recipe) {
        if (!recipe.inputs.containsKey(recipe.feed) || recipe.inputs.size() > 2 || recipe.outputs.isEmpty()
                || recipe.ticks < 2 || recipe.ticks > 1200 || reactions().contains(recipe)) {
            throw new IllegalStateException("Invalid mineral process " + recipe.feed);
        }
        var routes = REACTIONS.computeIfAbsent(phase(recipe.feed), ignored -> new ArrayList<>());
        int index = routes.size();
        routes.add(recipe);
        var input = MaterialLedger.EMPTY;
        for (var term : recipe.inputs.entrySet()) input = input.plus(amount(term.getKey(), term.getValue()));
        var output = recipe.outputs.entrySet().stream().map(e -> amount(e.getKey(), e.getValue())).toList();
        String key = index == 0 ? recipe.feed
                : recipe.feed + "/" + recipe.method + "/" + recipe.outputs.keySet().iterator().next();
        new MaterialProcessDefinition(id("mineral/" + key), input, output, Rule.EXPLICIT_TRANSFORMATION, recipe.ticks - 1);
    }

    static MineralProcessingRecipe crushing(ResourceLocation recipe, ItemStack feed, List<MaterialLedger> products) {
        var definition = new MaterialProcessDefinition(recipe, MaterialStackPacking.readCanonicalStack(feed),
                products, Rule.EXPLICIT_TRANSFORMATION, JawCrusherBlockEntity.STROKES_PER_BATCH);
        return new MineralProcessingRecipe(recipe, definition, feed, products.stream().map(ImpurityMaterials::create).toList());
    }

    static void hint(MaterialIdentity identity, List<Component> lines) {
        if (identity.equals(MaterialCatalog.ALUMINIUM_OXIDE)) {
            lines.add(Component.translatable("message.astratech.aluminium.alumina_hint").withStyle(ChatFormatting.GOLD));
            return;
        }
        var deposit = broken(identity);
        if (deposit != null) {
            lines.add(Component.translatable("mineral.astratech.sort", method(deposit.method()), deposit.recovery())
                    .withStyle(ChatFormatting.GOLD));
        }
        var routes = REACTIONS.getOrDefault(identity, List.of());
        if (routes.isEmpty()) return;
        var recipe = routes.get(0);
        Component ingredient = recipe.reagent().isEmpty() ? Component.empty()
                : Component.translatable("mineral.astratech.with", MaterialNames.material(phase(recipe.reagent())));
        lines.add(Component.translatable("mineral.astratech.react", method(recipe.method), ingredient,
                MaterialNames.material(phase(recipe.outputs.keySet().iterator().next()))).withStyle(ChatFormatting.GOLD));
    }

    static MaterialLedger read(ItemStack input) {
        if (input.isEmpty() || input.getCount() > input.getMaxStackSize()) return MaterialLedger.EMPTY;
        try {
            return MaterialStackPacking.readCanonicalStack(input.copyWithCount(1));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return MaterialLedger.EMPTY;
        }
    }

    static MaterialLot single(MaterialLedger input) {
        return input.amountsMicrograms().size() == 1 ? input.amountsMicrograms().keySet().iterator().next() : null;
    }

    private static boolean pure(MaterialLedger input, String key) {
        var lot = single(input);
        if (lot == null || !lot.identity().equals(phase(key))) return false;
        if (lot.constituents().amountsMicrograms().isEmpty()) return true;
        if (lot.identity().kind() == MaterialKind.MIXTURE && lot.constituents().amountsMicrograms().size() == 1) {
            return MaterialDefinitions.defaultLot(lot.identity()).filter(lot::equals).isPresent();
        }
        if (lot.identity().kind() == MaterialKind.COMPOUND) {
            // Canonical stack decoding has already checked the actual lot's formula bounds.
            // Complementary aliquots can retain a different valid integer remainder allocation.
            // prepare() partitions that actual lot and audits the exact vector before accepting it.
            return true;
        }
        return false;
    }

    static Reaction reaction(MaterialLedger feed) {
        return reaction(feed, 0);
    }

    static Reaction reaction(MaterialLedger feed, int selected) {
        var lot = single(feed);
        if (lot == null) return null;
        var routes = REACTIONS.getOrDefault(lot.identity(), List.of());
        if (routes.isEmpty()) return null;
        var route = routes.get(Math.floorMod(selected, routes.size()));
        if (feed.totalMicrograms() < route.inputs.get(route.feed)) return null;
        return pure(feed, route.feed) ? route : null;
    }

    static boolean accepts(boolean sorter, int slot, ItemStack input, ItemStack primary, int selected) {
        var feed = read(input);
        if (sorter) return slot == 0 && (separation(feed) != null || CupriteTailings.read(input, feed) != null);
        if (slot == 0) return options(input).stream().anyMatch(route -> pure(feed, route.feed)
                && feed.totalMicrograms() >= route.inputs.get(route.feed));
        if (slot != 1 || feed.amountsMicrograms().isEmpty()) return false;
        var routes = options(primary);
        if (routes.isEmpty()) return false;
        var route = routes.get(Math.floorMod(selected, routes.size()));
        String reagent = route.reagent();
        if (reagent.isEmpty()) return false;
        if (input.is(Items.CHARCOAL)) return reagent.equals("carbon");
        return feed.totalMicrograms() >= route.inputs.get(reagent) && pure(feed, reagent);
    }

    private static Deposit separation(MaterialLedger feed) {
        var lot = single(feed);
        if (lot == null) return null;
        Deposit rock = broken(lot.identity());
        if (rock == null || feed.totalMicrograms() != lot.basisMicrograms()) return null;
        var actual = lot.constituents();
        var target = actual.amountsMicrograms().getOrDefault(MaterialDefinitions.defaultLot(phase(rock.material())).orElseThrow(), 0L);
        var gangue = actual.amountsMicrograms().getOrDefault(MaterialLot.fixed(phase(rock.gangue())), 0L);
        if (target <= 0 || gangue <= 0 || actual.amountsMicrograms().size() != 2) return null;
        if (target > rock.targetMass() || gangue > rock.gangueMass()) return null;
        // Compare the two reduced fractions exactly. Multiplying the full masses would overflow long.
        long common = gcd(rock.targetMass(), target);
        long parts = rock.targetMass() / common;
        long units = target / common;
        if (parts > 1000 || rock.gangueMass() % parts != 0 || rock.gangueMass() / parts * units != gangue) return null;
        return rock;
    }

    private static long gcd(long a, long b) {
        while (b != 0) {
            long remainder = a % b;
            a = b;
            b = remainder;
        }
        return a;
    }

    static long primaryRecovery(Deposit rock, long original, long quantum) {
        return (original * rock.recovery() / 100 / quantum) * quantum;
    }

    public static Plan sort(ItemStack stack) {
        MaterialLedger feed = read(stack);
        Deposit rock = separation(feed);
        if (rock == null) {
            var scavenging = CupriteTailings.read(stack, feed);
            if (scavenging == null) return null;
            return plan("cuprite_scavenging", "scavenging", scavenging.ticks(), feed, scavenging.products());
        }
        var children = single(feed).constituents();
        var target = MaterialDefinitions.defaultLot(phase(rock.material())).orElseThrow();
        long original = children.amountsMicrograms().get(target);
        long recovered = primaryRecovery(rock, original, target.basisMicrograms());
        if (recovered == 0) return null;
        var remainder = new LinkedHashMap<>(children.amountsMicrograms());
        remainder.put(target, original - recovered);
        var products = List.of(MaterialLedger.of(target, recovered), enclose(TAILINGS, MaterialLedger.of(remainder)));
        int ticks = switch (rock.method()) { case "gravity" -> 80; case "magnetic" -> 100; default -> 120; };
        return plan(rock.key() + "_separation", rock.method(), ticks, feed, products);
    }

    public static Plan react(ItemStack primary, ItemStack secondary) {
        return react(primary, secondary, 0);
    }

    public static Plan react(ItemStack primary, ItemStack secondary, int selected) {
        try {
            return prepare(primary, secondary, selected);
        } catch (IllegalArgumentException | ArithmeticException incompatible) {
            return null;
        }
    }

    private static Plan prepare(ItemStack primary, ItemStack secondary, int selected) {
        MaterialLedger feed = read(primary);
        var routes = options(primary);
        if (routes.isEmpty()) return null;
        Reaction reaction = routes.get(Math.floorMod(selected, routes.size()));
        if (!pure(feed, reaction.feed) || feed.totalMicrograms() < reaction.inputs.get(reaction.feed)) return null;
        String reagent = reaction.reagent();
        if (reagent.isEmpty() != secondary.isEmpty()) return null;
        MaterialLedger charge = read(secondary);
        long extent = Math.min(32000, feed.totalMicrograms() / reaction.inputs.get(reaction.feed));
        List<MaterialLedger> outputs = new ArrayList<>();
        if (!reagent.isEmpty()) {
            MaterialLedger available = charge;
            if (secondary.is(Items.CHARCOAL) && reagent.equals("carbon")) {
                var charcoal = MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX).orElseThrow();
                if (!charge.equals(MaterialLedger.of(charcoal, charcoal.basisMicrograms()))) return null;
                var split = new LinkedHashMap<>(charcoal.constituents().amountsMicrograms());
                available = amount("carbon", split.remove(MaterialLot.fixed(phase("carbon"))));
                outputs.add(MaterialLedger.of(split));
            }
            boolean charcoalBatch = secondary.is(Items.CHARCOAL) && reagent.equals("carbon");
            if (!charcoalBatch && !pure(available, reagent)) return null;
            long need = reaction.inputs.get(reagent);
            extent = Math.min(extent, available.totalMicrograms() / need);
            retain(outputs, available, need * extent);
        }
        if (extent < 1) return null;
        retain(outputs, feed, reaction.inputs.get(reaction.feed) * extent);
        List<MaterialLedger> results = new ArrayList<>();
        for (var output : reaction.outputs.entrySet()) {
            results.add(amount(output.getKey(), Math.multiplyExact(output.getValue(), extent)));
        }
        results.addAll(outputs);
        // The first route retains its saved alpha.2 ID and fingerprint, including paid work.
        // Additional routes use content keys so later catalogue additions cannot renumber them.
        String key = reaction.equals(routes.get(0)) ? reaction.feed
                : reaction.feed + "/" + reaction.method + "/" + reaction.outputs.keySet().iterator().next();
        return plan(key,
                reaction.method, reaction.ticks, feed.plus(charge), results);
    }

    private static void retain(List<MaterialLedger> products, MaterialLedger available, long used) {
        long left = available.totalMicrograms() - used;
        if (left <= 0) return;
        var lot = single(available);
        // Keep the actual lot key whenever the remaining quantity is a whole number of its stored units.
        products.add(left % lot.basisMicrograms() == 0 ? MaterialLedger.of(lot, left) : available.partition(used).remainder());
    }

    private static Plan plan(String key, String method, int ticks, MaterialLedger feed, List<MaterialLedger> products) {
        // The shared runner commits on the tick following its progress steps. Both are paid.
        var definition = new MaterialProcessDefinition(id("mineral/" + key), feed, products,
                Rule.EXPLICIT_TRANSFORMATION, ticks - 1);
        return new Plan(method, ticks, definition, products.stream().map(ImpurityMaterials::create).toList());
    }
}
