package org.astratech.content.kiln;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.registry.ModContent;
import org.astratech.content.progression.WorkshopProgress;

public final class KilnBlockEntity extends BlockEntity implements MenuProvider {
    public static final int INPUT = 0;
    public static final int REDUCTANT = 1;
    public static final int OUTPUT = 2;
    public static final int RESIDUE = 3;
    public static final TagKey<Item> REDUCTANTS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("astratech", "kiln_reductants"));

    private int progress;
    private ResourceLocation activeRecipe;
    private final ItemStackHandler inventory = new ItemStackHandler(4) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return acceptsItem(level, slot, stack);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot >= OUTPUT ? super.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };
    // Menus share the saved inventory, but players may recover feed that automation cannot extract.
    private final IItemHandlerModifiable playerInventory = new IItemHandlerModifiable() {
        @Override
        public int getSlots() {
            return inventory.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return inventory.getStackInSlot(slot);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            ItemStack previous = inventory.getStackInSlot(slot);
            boolean removesFeed = slot <= REDUCTANT && (stack.getCount() < previous.getCount()
                    || !ItemStack.isSameItemSameTags(previous, stack));
            inventory.setStackInSlot(slot, stack);
            if (removesFeed) {
                cancelBatch();
            }
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return inventory.insertItem(slot, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack remaining = inventory.getStackInSlot(slot).copy();
            ItemStack extracted = remaining.split(amount);
            if (!simulate && !extracted.isEmpty()) {
                setStackInSlot(slot, remaining);
            }
            return extracted;
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return inventory.isItemValid(slot, stack);
        }
    };

    public KilnBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.KILN_ENTITY.get(), pos, state);
    }

    public IItemHandler automationInventory() {
        return inventory;
    }

    public IItemHandlerModifiable playerInventory() {
        return playerInventory;
    }

    public static boolean acceptsItem(Level level, int slot, ItemStack stack) {
        return !stack.isEmpty() && switch (slot) {
            case INPUT -> level != null && level.getRecipeManager().getAllRecipesFor(ModContent.KILN_RECIPE.get())
                    .stream().anyMatch(recipe -> recipe.ingredient().test(stack));
            case REDUCTANT -> stack.is(REDUCTANTS);
            default -> false;
        };
    }

    public boolean acceptsPlayerItem(ItemStack stack) {
        return inventory.isItemValid(INPUT, stack) || inventory.isItemValid(REDUCTANT, stack);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.astratech.kiln");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new KilnMenu(containerId, playerInventory, this);
    }

    public int progress() {
        return progress;
    }

    public int duration() {
        return recipe().map(holder -> holder.value().duration()).orElse(0);
    }

    /** Read-only diagnostics; starting, pausing and committing batches remain the tick's responsibility. */
    public Status status() {
        if (!isFormed()) {
            return Status.INCOMPLETE;
        }
        Optional<RecipeHolder<KilnRecipe>> candidate = recipe();
        if (candidate.isEmpty()) {
            return Status.MISSING_INPUT;
        }
        KilnRecipe recipe = candidate.get().value();
        ItemStack reductant = inventory.getStackInSlot(REDUCTANT);
        if (reductant.getCount() < recipe.reductantCount() || !recipe.reductant().test(reductant)) {
            return Status.MISSING_REDUCTANT;
        }
        if (!recipe.acceptsMaterials(inventory.getStackInSlot(INPUT), reductant)) {
            return Status.INVALID_MATERIALS;
        }
        if (!hasOutputSpace(recipe)) {
            return Status.OUTPUT_FULL;
        }
        if (progress >= recipe.duration() && level instanceof ServerLevel server
                && !AtmosphereLedger.get(server).canRecord(recipe.emissions())) {
            return Status.ATMOSPHERE_FULL;
        }
        return activeRecipe != null ? Status.RUNNING : Status.READY;
    }

    public enum Status {
        INCOMPLETE("incomplete"),
        MISSING_INPUT("missing_input"),
        MISSING_REDUCTANT("missing_reductant"),
        INVALID_MATERIALS("invalid_materials"),
        OUTPUT_FULL("output_full"),
        ATMOSPHERE_FULL("atmosphere_full"),
        RUNNING("running"),
        READY("ready");

        private final String translationKey;

        Status(String name) {
            translationKey = "gui.astratech.kiln.status." + name;
        }

        public String translationKey() {
            return translationKey;
        }

        public static Status fromId(int id) {
            Status[] statuses = values();
            return id >= 0 && id < statuses.length ? statuses[id] : INCOMPLETE;
        }
    }

    public boolean isFormed() {
        return level != null && KilnStructure.isFormed(level, worldPosition, getBlockState().getValue(KilnBlock.FACING));
    }

    public KilnStructure.Inspection inspection() {
        return level == null ? new KilnStructure.Inspection(KilnStructure.Failure.UNLOADED, worldPosition)
                : KilnStructure.inspect(level, worldPosition, getBlockState().getValue(KilnBlock.FACING));
    }

    private Optional<RecipeHolder<KilnRecipe>> recipe() {
        return level == null ? Optional.empty() : level.getRecipeManager().getRecipeFor(ModContent.KILN_RECIPE.get(),
                new SingleRecipeInput(inventory.getStackInSlot(INPUT)), level).map(RecipeHolder::of);
    }

    private boolean hasOutputSpace(KilnRecipe recipe) {
        return hasSpace(OUTPUT, recipe.result()) && hasSpace(RESIDUE, recipe.byproduct());
    }

    private boolean hasSpace(int slot, ItemStack result) {
        ItemStack output = inventory.getStackInSlot(slot);
        return (output.isEmpty() || ItemStack.isSameItemSameTags(output, result))
                && output.getCount() + result.getCount() <= Math.min(inventory.getSlotLimit(slot), result.getMaxStackSize());
    }

    // Work runs once per second. A batch is committed only after a final structure and recipe check.
    public static void tick(Level level, BlockPos pos, BlockState state, KilnBlockEntity kiln) {
        if (level.getGameTime() % 20 != 0) {
            return;
        }
        kiln.advanceWork(20);
    }

    /** Local hand-off for a future power API; units are additional kiln progress ticks, not stored energy. */
    public void applyExternalWorkBudget(int workUnits) {
        if (workUnits <= 0 || level == null || level.isClientSide) {
            return;
        }
        advanceWork(Math.min(workUnits, 72000));
    }

    private void advanceWork(int workTicks) {
        Optional<RecipeHolder<KilnRecipe>> candidate = recipe();
        if (!isFormed() || candidate.isEmpty()) {
            cancelBatch();
            return;
        }
        RecipeHolder<KilnRecipe> holder = candidate.get();
        if (activeRecipe != null && !activeRecipe.equals(holder.id())) {
            cancelBatch();
        }
        KilnRecipe recipe = holder.value();
        if (!recipe.acceptsMaterials(inventory.getStackInSlot(INPUT), inventory.getStackInSlot(REDUCTANT))) {
            cancelBatch();
            return;
        }
        if (!hasOutputSpace(recipe)) {
            setLit(false);
            return;
        }
        if (activeRecipe == null) {
            activeRecipe = holder.id();
        }
        progress = (int) Math.min(Integer.MAX_VALUE, (long) progress + workTicks);
        setLit(true);
        if (progress >= recipe.duration()) {
            AtmosphereLedger atmosphere = AtmosphereLedger.get((ServerLevel) level);
            // Check for overflow before changing any inventory. Nothing is burned on a cancelled batch.
            if (!atmosphere.canRecord(recipe.emissions())) {
                setLit(false);
                return;
            }
            consume(INPUT, recipe.inputCount());
            consume(REDUCTANT, recipe.reductantCount());
            appendOutput(OUTPUT, recipe.result());
            appendOutput(RESIDUE, recipe.byproduct());
            atmosphere.record(recipe.emissions());
            cancelBatch();
            WorkshopProgress.onKilnCompleted((ServerLevel) level, worldPosition, player ->
                    player.containerMenu instanceof KilnMenu menu && menu.controllerPos().equals(worldPosition));
        }
        setChanged();
    }

    private void appendOutput(int slot, ItemStack result) {
        result.grow(inventory.getStackInSlot(slot).getCount());
        inventory.setStackInSlot(slot, result);
    }

    private void consume(int slot, int count) {
        ItemStack remaining = inventory.getStackInSlot(slot).copy();
        remaining.shrink(count);
        inventory.setStackInSlot(slot, remaining);
    }

    private void cancelBatch() {
        if (activeRecipe != null || progress != 0) {
            progress = 0;
            activeRecipe = null;
            setChanged();
        }
        setLit(false);
    }

    private void setLit(boolean lit) {
        if (level != null && getBlockState().getValue(KilnBlock.LIT) != lit) {
            level.setBlock(worldPosition, getBlockState().setValue(KilnBlock.LIT, lit), Block.UPDATE_CLIENTS);
        }
    }

    public void insertFromPlayer(Player player, ItemStack held) {
        for (int slot = INPUT; slot <= REDUCTANT; slot++) {
            ItemStack remainder = inventory.insertItem(slot, held.copy(), false);
            int inserted = held.getCount() - remainder.getCount();
            if (inserted > 0) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(inserted);
                }
                return;
            }
        }
    }

    public void collect(Player player, boolean withdrawAll) {
        if (withdrawAll) {
            cancelBatch();
        }
        for (int slot = withdrawAll ? INPUT : OUTPUT; slot <= RESIDUE; slot++) {
            ItemStack stack = inventory.getStackInSlot(slot).copy();
            inventory.setStackInSlot(slot, ItemStack.EMPTY);
            if (!player.addItem(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
    }

    public void showStatus(Player player) {
        KilnStructure.Inspection inspection = inspection();
        if (!inspection.formed()) {
            player.displayClientMessage(inspection.message(), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.astratech.kiln.status",
                Component.translatable(status().translationKey()),
                inventory.getStackInSlot(INPUT).getCount(), inventory.getStackInSlot(REDUCTANT).getCount(),
                inventory.getStackInSlot(OUTPUT).getCount(), inventory.getStackInSlot(RESIDUE).getCount(), progress / 20), true);
    }

    public void dropContents() {
        if (level != null && !level.isClientSide) {
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                Block.popResource(level, worldPosition, inventory.getStackInSlot(slot).copy());
                inventory.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.serializeNBT());
        tag.putInt("Progress", progress);
        if (activeRecipe != null) {
            tag.putString("ActiveRecipe", activeRecipe.toString());
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        inventory.deserializeNBT(tag.getCompound("Inventory"));
        if (inventory.getSlots() < 4) {
            var previous = java.util.stream.IntStream.range(0, inventory.getSlots())
                    .mapToObj(slot -> inventory.getStackInSlot(slot).copy()).toList();
            inventory.setSize(4);
            for (int slot = 0; slot < previous.size(); slot++) {
                inventory.setStackInSlot(slot, previous.get(slot));
            }
        }
        activeRecipe = ResourceLocation.tryParse(tag.getString("ActiveRecipe"));
        progress = activeRecipe == null ? 0 : net.minecraft.util.Mth.clamp(tag.getInt("Progress"), 0, 72000);
    }
}
