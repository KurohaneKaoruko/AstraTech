package org.astratech.integration;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.astratech.platform.forge.recipe.RecipeInput;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Audits declared conversion contracts, never arbitrary recipes or every member of a common tag. */
@EventBusSubscriber(modid = AstraTech.MOD_ID)
public final class MaterialInteropAudit {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> METALS = List.of("copper", "iron", "gold");

    private MaterialInteropAudit() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        auditServer(event.getServer());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null && event.getPlayerList().getServer().overworld() != null) {
            auditServer(event.getPlayerList().getServer());
        }
    }

    /** Read-only audit for explicit vanilla storage-form recipes. Duplicate element conversions are not contracts. */
    public static List<ResourceLocation> audit(Level level) {
        for (ResourceLocation id : MetalFormRecipes.DISABLED) {
            if (level.getRecipeManager().byKey(id).isPresent()) {
                throw new IllegalStateException("Cold metal conversion remains loaded: " + id);
            }
        }
        return List.copyOf(MetalFormRecipes.DISABLED);
    }

    /**
     * Executes one actual crafting/stonecutting operation without changing its input inventory.
     * These recipe types consume one item per occupied input slot, not the entire stack in that slot.
     * Every assembled output item and every returned stack is included; unknown contents fail closed.
     * Exposed for loaded-loop GameTests and deliberately malformed recipe fixtures.
     */
    public static Exchange evaluate(RecipeHolder<?> holder, RecipeInput input, Level level) {
        try {
            if (holder.value() instanceof CraftingRecipe crafting && input instanceof CraftingInput grid) {
                return evaluateRecipe(crafting, grid, level);
            }
            if (holder.value() instanceof StonecutterRecipe stonecutting && input instanceof SingleRecipeInput single) {
                return evaluateRecipe(stonecutting, single, level);
            }
            throw new IllegalArgumentException("Unsupported conversion/input type: " + holder.value().getType());
        } catch (RuntimeException exception) {
            throw new IllegalStateException(holder.id() + ": " + exception.getMessage(), exception);
        }
    }

    public record Exchange(ItemStack output, List<ItemStack> remainders,
                           MaterialComposition consumed, MaterialComposition produced) {
    }

    private static <I extends net.minecraft.world.Container> Exchange evaluateRecipe(Recipe<I> recipe, I input, Level level) {
        List<ItemStack> before = new ArrayList<>();
        MaterialComposition consumed = MaterialComposition.ZERO;
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            ItemStack stack = input.getItem(slot).copy();
            before.add(stack);
            consumed = consumed.plus(contents(stack.isEmpty() ? stack : stack.copyWithCount(1)));
        }
        require(!consumed.elements().isEmpty(), "A conversion must consume known material");
        require(recipe.matches(input, level), "Loaded recipe does not match the declared source and input counts");
        ItemStack output = recipe.assemble(input, level.registryAccess());
        require(!output.isEmpty(), "Loaded recipe assembled an empty output");
        List<ItemStack> remainders = recipe.getRemainingItems(input).stream().map(ItemStack::copy).toList();
        require(remainders.size() == input.getContainerSize(), "Remainder slots differ from the actual input slots");
        MaterialComposition produced = contents(output);
        for (ItemStack remainder : remainders) {
            produced = produced.plus(contents(remainder));
        }
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            require(ItemStack.matches(before.get(slot), input.getItem(slot)),
                    "Recipe mutated source inventory/components at slot " + slot);
        }
        require(consumed.equals(produced), "Elemental imbalance: consumed=" + consumed.elements()
                + ", output plus all remainders=" + produced.elements()
                + "; assembled=" + describe(output) + ", remainders=" + remainders);
        return new Exchange(output.copy(), remainders, consumed, produced);
    }

    private static void auditServer(MinecraftServer server) {
        try {
            MetalFormRecipes.apply(server.getRecipeManager());
            List<ResourceLocation> checked = audit(server.overworld());
            LOGGER.info("ASTRATECH_INTEROP_AUDIT_PASS: {} explicit loaded vanilla-form contracts: {}",
                    checked.size(), checked);
        } catch (RuntimeException exception) {
            MetalFormRecipes.apply(server.getRecipeManager());
            LOGGER.error("Metal form audit rejected an unfiltered cold conversion", exception);
            throw exception;
        }
    }

    private static MaterialComposition contents(ItemStack stack) {
        return stack.isEmpty() ? MaterialComposition.ZERO : known(stack).times(stack.getCount());
    }

    private static MaterialComposition known(ItemStack stack) {
        return MaterialProfiles.find(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown physical contents for " + describe(stack) + "; register/review an explicit profile, never infer mass from a tag"));
    }

    private static ItemStack registeredStack(String itemId) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(itemId))
                .orElseThrow(() -> new IllegalArgumentException("Missing declared material item " + itemId)));
    }

    private static String describe(ItemStack stack) {
        return stack.isEmpty() ? "empty" : stack.getCount() + "x " + BuiltInRegistries.ITEM.getKey(stack.getItem())
                + " components=" + stack.getTag();
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }

}
