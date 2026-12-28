package org.astratech.content.stockroom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Optional;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import org.astratech.content.stockroom.PacketBundleItem.Contents;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.platform.forge.recipe.CraftingInput;

/** One result per click. When unpacking, ResultSlot returns the balance in the same input cell. */
public final class PacketBundleRecipe extends CustomRecipe implements MassAuditableRecipe {
    public PacketBundleRecipe(ResourceLocation id, CraftingBookCategory category) { super(id, category); }

    private record Transfer(ItemStack result, int slot, ItemStack balance) { }

    @Override public boolean canCraftInDimensions(int width, int height) {
        return width == height && (width == 2 || width == 3);
    }

    private Optional<Transfer> plan(CraftingContainer grid) {
        if (!canCraftInDimensions(grid.getWidth(), grid.getHeight())
                || grid.getContainerSize() != grid.getWidth() * grid.getHeight()) return Optional.empty();
        try {
            int occupied = 0, units = 0, slot = -1;
            var paid = MaterialLedger.EMPTY;
            Contents first = null;
            for (int i = 0; i < grid.getContainerSize(); i++) {
                var stack = grid.getItem(i);
                if (stack.isEmpty()) continue;
                var next = PacketBundleItem.read(stack).orElse(null);
                if (next == null || (first != null && !first.samePacket(next))) return Optional.empty();
                if (first == null) first = next;
                slot = i;
                occupied++;
                units += next.units();
                if (units > PacketBundleItem.CAPACITY) return Optional.empty();
                paid = paid.plus(next.total());
            }
            if (first == null || units < 2) return Optional.empty();
            Contents result = first.withUnits(occupied == 1 ? 1 : units);
            Contents balance = occupied == 1 ? first.withUnits(units - 1) : null;
            MaterialLedger returned = balance == null ? result.total() : result.total().plus(balance.total());
            if (!paid.equals(returned)) return Optional.empty();
            MaterialRecipeAudit.requireConserved(paid.elementalComposition(), returned.elementalComposition());
            return Optional.of(new Transfer(result.stack(), slot, balance == null ? ItemStack.EMPTY : balance.stack()));
        } catch (ArithmeticException | IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    @Override public boolean matches(CraftingContainer grid, Level level) { return plan(grid).isPresent(); }

    @Override public ItemStack assemble(CraftingContainer grid, RegistryAccess registries) {
        return plan(grid).map(Transfer::result).orElse(ItemStack.EMPTY);
    }

    @Override public NonNullList<ItemStack> getRemainingItems(CraftingContainer grid) {
        var items = NonNullList.withSize(grid.getContainerSize(), ItemStack.EMPTY);
        plan(grid).ifPresent(t -> items.set(t.slot(), t.balance()));
        return items;
    }

    @Override public RecipeSerializer<?> getSerializer() { return StockroomContent.RECIPE.get(); }

    /** Replay both directions on registered carriers. plan() checks the actual lots for every dynamic layout. */
    @Override public void audit(RegistryAccess registries) {
        var water = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, 37L), 37L);
        var carbon = MaterialLedger.of(MaterialDefinitions.lot(MaterialDefinitions.pureElement("carbon"), 17L), 17L);
        for (int width : new int[]{2, 3}) {
            var unit = width == 2 ? water : carbon.plus(water);
            var packet = ImpurityMaterials.create(unit);
            var cells = new ArrayList<>(Collections.nCopies(width * width, packet));
            var input = CraftingInput.of(width, width, cells);
            var packed = assemble(input, registries);
            var bundle = PacketBundleItem.contents(packed).orElseThrow();
            if (!bundle.total().equals(unit.times(cells.size())) || !ItemStack.matches(bundle.packet(), packet)
                    || getRemainingItems(input).stream().anyMatch(s -> !s.isEmpty())) {
                throw new IllegalStateException("Packing must retain every paid packet");
            }
            Collections.fill(cells, ItemStack.EMPTY);
            cells.set(cells.size() - 1, packed);
            var split = CraftingInput.of(width, width, cells);
            var returned = assemble(split, registries);
            var left = getRemainingItems(split);
            var balance = PacketBundleItem.contents(left.get(cells.size() - 1)).orElseThrow();
            if (!ItemStack.matches(returned, packet) || !ItemStack.matches(balance.packet(), packet)
                    || left.stream().filter(s -> !s.isEmpty()).count() != 1
                    || !balance.total().plus(ImpurityMaterials.requireContents(returned)).equals(bundle.total())) {
                throw new IllegalStateException("Unpacking must return exactly one packet and its original balance");
            }
            cells.set(0, ImpurityMaterials.create(carbon));
            if (plan(CraftingInput.of(width, width, cells)).isPresent()) throw new IllegalStateException("Mixed packets");
        }
    }
}
