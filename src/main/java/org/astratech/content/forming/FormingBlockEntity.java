package org.astratech.content.forming;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.content.processing.WorkshopLine;
import org.astratech.content.progression.WorkshopProgress;
import org.astratech.integration.power.LimitedEnergyStorage;
import org.astratech.integration.power.PowerBudget;
import org.astratech.integration.power.PowerCapabilityRegistration;
import org.astratech.integration.power.PowerWorkService;
import org.astratech.integration.power.WorkConversion;

public final class FormingBlockEntity extends BlockEntity implements MenuProvider, MechanicalWorkReceiver {
    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    public static final int STROKE_INTERVAL = 4;
    /** Game calibration: 20 NeoForge FE = one ordinary stroke; copper plate/rod/wire batches cost 400/200/200 FE. */
    public static final int FE_PER_POWERED_STROKE = 20;
    public static final int FE_CAPACITY = 10_000;
    private static final int MAX_FE_RECEIVE_PER_TICK = 1_000;

    private final PowerWorkService power = new PowerWorkService(FE_CAPACITY,
            new WorkConversion(FE_PER_POWERED_STROKE, 1, 1));
    // Delegate FE operations to the core; keep the world-tick receive budget and dirty tracking here.
    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        private final IEnergyStorage delegate = new LimitedEnergyStorage(
                PowerCapabilityRegistration.energyStorage(power), MAX_FE_RECEIVE_PER_TICK, 0);

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (level == null || level.isClientSide || isRemoved()) {
                return 0;
            }
            int request = Math.min(maxReceive, remainingFeReceiveBudget());
            int accepted = delegate.receiveEnergy(request, simulate);
            if (accepted > 0 && !simulate) {
                long now = level.getGameTime();
                feReceivedThisTick = (now == lastFeReceiveTick ? feReceivedThisTick : 0) + accepted;
                lastFeReceiveTick = now;
                setChanged();
            }
            return accepted;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return delegate.extractEnergy(maxExtract, simulate);
        }

        @Override
        public int getEnergyStored() {
            return delegate.getEnergyStored();
        }

        @Override
        public int getMaxEnergyStored() {
            return delegate.getMaxEnergyStored();
        }

        @Override
        public boolean canExtract() {
            return delegate.canExtract();
        }

        @Override
        public boolean canReceive() {
            return level != null && !level.isClientSide && !isRemoved()
                    && remainingFeReceiveBudget() > 0 && delegate.canReceive();
        }
    };
    private long lastFeReceiveTick = Long.MIN_VALUE;
    private int feReceivedThisTick;
    private ResourceLocation selectedRecipe;
    private ResourceLocation activeRecipe;
    private ItemStack activeInput = ItemStack.EMPTY;
    private CompoundTag activeDefinition = new CompoundTag();
    private FormingRecipe verifiedDefinition;
    private long lastStrokeTime = Long.MIN_VALUE;
    private final WorkshopLine line = new WorkshopLine();
    private int progress;
    private final ItemStackHandler inventory = new ItemStackHandler(2) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT && recipes().stream().anyMatch(holder -> holder.value().acceptsInput(stack));
        }

        @Override
        protected void onContentsChanged(int slot) {
            if (slot == INPUT) {
                inputChanged();
            }
            if (!line.moving()) setChanged();
        }
    };
    private final IItemHandler automation = new IItemHandler() {
        @Override
        public int getSlots() {
            return 2;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return operational() ? inventory.getStackInSlot(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot == INPUT && operational() ? inventory.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot == OUTPUT && operational() ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return operational() && inventory.isItemValid(slot, stack);
        }
    };
    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Optional<RecipeHolder<FormingRecipe>> recipe = selectedRecipe();
            return switch (index) {
                case FormingMenu.PROGRESS -> progress;
                case FormingMenu.STROKES -> recipe.map(holder -> holder.value().strokes()).orElse(0);
                case FormingMenu.SELECTED -> recipe.map(holder -> recipes().indexOf(holder)).orElse(-1);
                case FormingMenu.STATUS -> workStatus();
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            // Server work state is changed only by validated menu actions, never by data-slot writes.
        }

        @Override
        public int getCount() {
            return FormingMenu.DATA_COUNT;
        }
    };

    public FormingBlockEntity(BlockPos pos, BlockState state) {
        super(FormingContent.FORMING_ENTITY.get(), pos, state);
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    public IItemHandler automationInventory() {
        return automation;
    }

    public IEnergyStorage energyStorage() {
        return energyStorage;
    }

    @Override
    public boolean operational() {
        return level != null && !level.isClientSide && !isRemoved()
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                && level.getBlockState(worldPosition).is(FormingContent.MANUAL_FORMING_PRESS.get());
    }

    @Override
    public Direction facing() {
        return getBlockState().getValue(FormingBlock.FACING);
    }

    private int remainingFeReceiveBudget() {
        if (level == null) {
            return 0;
        }
        return level.getGameTime() == lastFeReceiveTick
                ? Math.max(0, MAX_FE_RECEIVE_PER_TICK - feReceivedThisTick) : MAX_FE_RECEIVE_PER_TICK;
    }

    ItemStackHandler menuInventory() {
        return inventory;
    }

    public int progress() {
        return progress;
    }

    public ResourceLocation selectedRecipeId() {
        return selectedRecipe;
    }

    public int lineInputCount(ItemStack stack) {
        return recipes().stream().filter(holder -> selectedRecipe == null || selectedRecipe.equals(holder.id()))
                .map(RecipeHolder::value).filter(recipe -> recipe.acceptsMaterials(stack))
                .mapToInt(FormingRecipe::inputCount).findFirst().orElse(0);
    }

    public List<RecipeHolder<FormingRecipe>> recipes() {
        return level == null ? List.of() : level.getRecipeManager().getAllRecipesFor(FormingContent.FORMING_RECIPE.get())
                .stream().map(RecipeHolder::of).sorted(Comparator.comparing(holder -> holder.id().toString())).toList();
    }

    private Optional<RecipeHolder<FormingRecipe>> selectedRecipe() {
        return selectedRecipe(true);
    }

    private Optional<RecipeHolder<FormingRecipe>> selectedRecipe(boolean initialize) {
        List<RecipeHolder<FormingRecipe>> recipes = recipes();
        if (selectedRecipe == null && !recipes.isEmpty()) {
            RecipeHolder<FormingRecipe> fallback = recipes.stream()
                    .filter(holder -> holder.value().acceptsInput(inventory.getStackInSlot(INPUT)))
                    .findFirst().orElse(recipes.get(0));
            if (initialize) {
                selectedRecipe = fallback.id();
                setChanged();
            }
            return Optional.of(fallback);
        }
        return recipes.stream().filter(holder -> holder.id().equals(selectedRecipe)).findFirst();
    }

    public boolean selectRecipe(Player player, int index) {
        List<RecipeHolder<FormingRecipe>> recipes = recipes();
        if (!canOperate(player) || index < 0 || index >= recipes.size()) {
            return false;
        }
        ResourceLocation next = recipes.get(index).id();
        if (!next.equals(selectedRecipe)) {
            cancelBatch();
            selectedRecipe = next;
            setChanged();
        }
        return true;
    }

    private boolean canOperate(Player player) {
        return level != null && !level.isClientSide && player.level() == level && player.isAlive()
                && !player.isSpectator() && player.containerMenu instanceof FormingMenu menu
                && menu.press() == this && menu.stillValid(player);
    }

    /** Player work still requires the real open menu, distance check and actual offhand tool. */
    public boolean applyStroke(Player player) {
        if (!canOperate(player)) {
            return false;
        }
        int multiplier = FormingTools.strokeMultiplier(player.getOffhandItem());
        int appliedStrokes = applyWork(multiplier);
        if (appliedStrokes == 0) {
            return false;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (appliedStrokes >= 2) {
                WorkshopProgress.onCrankUsed(serverPlayer);
            }
            MinecraftForge.EVENT_BUS.post(new FormingStrokeEvent(serverPlayer, this, multiplier, progress == 0));
        }
        return true;
    }

    /** Shared guarded work path for manual strokes and FE; returns only the work actually accepted. */
    private int applyWork(int multiplier) {
        validateBatch();
        Optional<RecipeHolder<FormingRecipe>> selected = selectedRecipe();
        if (selected.isEmpty()) {
            return 0;
        }
        RecipeHolder<FormingRecipe> holder = selected.get();
        FormingRecipe recipe = holder.value();
        if (!recipe.matches(new SingleRecipeInput(inventory.getStackInSlot(INPUT)), level) || !hasOutputSpace(recipe)) {
            return 0;
        }
        // Shared by every player using this block entity, including after reopening or restoring its NBT.
        long now = level.getGameTime();
        if (lastStrokeTime != Long.MIN_VALUE && now - lastStrokeTime < STROKE_INTERVAL) {
            return 0;
        }
        if (progress == 0) {
            activeRecipe = holder.id();
            activeInput = inventory.getStackInSlot(INPUT).copyWithCount(1);
            activeDefinition = recipe.workDefinition(level.registryAccess());
            verifiedDefinition = recipe;
        }
        int nextProgress = Math.min(recipe.strokes(), progress + multiplier);
        int appliedStrokes = nextProgress - progress;
        if (nextProgress >= recipe.strokes()) {
            if (!commit(recipe)) {
                return 0;
            }
        } else {
            progress = nextProgress;
        }
        lastStrokeTime = now;
        setChanged();
        level.playSound(null, worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.35F, 1.4F);
        return appliedStrokes;
    }

    /**
     * Read-only qualification for a single native work unit. The actual guarded work path remains the
     * only code that can advance progress or commit the output, so network simulation cannot reserve a
     * recipe, initialize a selection, or change a saved batch.
     */
    private boolean canApplyNativeWork() {
        if (!operational()) {
            return false;
        }
        long now = level.getGameTime();
        if (lastStrokeTime != Long.MIN_VALUE && now - lastStrokeTime < STROKE_INTERVAL) {
            return false;
        }
        Optional<RecipeHolder<FormingRecipe>> selected = selectedRecipe(false);
        if (selected.isEmpty()) {
            return false;
        }
        RecipeHolder<FormingRecipe> holder = selected.get();
        FormingRecipe recipe = holder.value();
        ItemStack input = inventory.getStackInSlot(INPUT);
        if (!recipe.matches(new SingleRecipeInput(input), level) || !hasOutputSpace(recipe)) {
            return false;
        }
        if (progress == 0) {
            return true;
        }
        if (!holder.id().equals(activeRecipe) || !ItemStack.isSameItemSameTags(activeInput, input)
                || progress >= recipe.strokes() || !recipe.acceptsMaterials(input)) {
            return false;
        }
        return verifiedDefinition == recipe
                || activeDefinition.equals(recipe.workDefinition(level.registryAccess()));
    }

    /** A native shaft pulse replaces one FE-powered stroke, but never a heating/resource operation. */
    @Override
    public int receiveWork(int maximum, Direction inputSide, boolean simulate) {
        if (maximum <= 0 || !operational() || inputSide != facing().getOpposite() || !canApplyNativeWork()) {
            return 0;
        }
        if (simulate) {
            return 1;
        }
        return applyWork(1) == 1 ? 1 : 0;
    }

    private boolean hasOutputSpace(FormingRecipe recipe) {
        ItemStack result = recipe.result();
        ItemStack output = inventory.getStackInSlot(OUTPUT);
        return (output.isEmpty() || ItemStack.isSameItemSameTags(output, result))
                && output.getCount() + result.getCount() <= Math.min(inventory.getSlotLimit(OUTPUT), result.getMaxStackSize());
    }

    private boolean commit(FormingRecipe recipe) {
        // Prepare both final stacks before touching the inventory. Server menu actions run on one thread.
        if (!recipe.matches(new SingleRecipeInput(inventory.getStackInSlot(INPUT)), level) || !hasOutputSpace(recipe)) {
            cancelBatch();
            return false;
        }
        ItemStack remaining = inventory.getStackInSlot(INPUT).copy();
        remaining.shrink(recipe.inputCount());
        ItemStack product = recipe.result();
        product.grow(inventory.getStackInSlot(OUTPUT).getCount());
        cancelBatch();
        inventory.setStackInSlot(INPUT, remaining);
        inventory.setStackInSlot(OUTPUT, product);
        return true;
    }

    void inputChanged() {
        ItemStack input = inventory.getStackInSlot(INPUT);
        if (progress > 0 && (!ItemStack.isSameItemSameTags(activeInput, input)
                || input.getCount() < activeDefinition.getInt("input_count"))) {
            cancelBatch();
        }
    }

    private void validateBatch() {
        if (progress == 0) {
            return;
        }
        Optional<RecipeHolder<FormingRecipe>> selected = selectedRecipe();
        if (selected.isEmpty()) {
            cancelBatch();
            return;
        }
        FormingRecipe recipe = selected.get().value();
        if (!selected.get().id().equals(activeRecipe)
                || !ItemStack.isSameItemSameTags(activeInput, inventory.getStackInSlot(INPUT))
                || progress >= recipe.strokes()
                || !recipe.acceptsMaterials(inventory.getStackInSlot(INPUT))) {
            cancelBatch();
            return;
        }
        if (verifiedDefinition != recipe) {
            if (!activeDefinition.equals(recipe.workDefinition(level.registryAccess()))) {
                cancelBatch();
            } else {
                verifiedDefinition = recipe;
            }
        }
    }

    /** Validation may discard invalid work; it never advances work, even with a complete inventory. */
    public static void validateTick(Level level, BlockPos pos, BlockState state, FormingBlockEntity press) {
        press.validateBatch();
    }

    /** At most one powered stroke per tick, also subject to the shared four-tick manual/FE interval. */
    public static void serverTick(Level level, BlockPos pos, BlockState state, FormingBlockEntity press) {
        if (level.isClientSide || press.isRemoved() || level.getBlockEntity(pos) != press) {
            return;
        }
        validateTick(level, pos, state, press);
        press.line.press(level, pos, press);
        if (press.power.availableWork() < 1 || !press.operational()) {
            return;
        }
        if (press.applyWork(1) > 0) {
            // The exposed capability is receive-only; nobody can drain this reserved FE during server work.
            if (press.power.consumePowerForWork(1).work() != 1) {
                throw new IllegalStateException("Validated forming work lost its reserved FE");
            }
            press.setChanged();
        }
    }

    private void cancelBatch() {
        progress = 0;
        activeRecipe = null;
        activeInput = ItemStack.EMPTY;
        activeDefinition = new CompoundTag();
        verifiedDefinition = null;
        setChanged();
    }

    private int workStatus() {
        Optional<RecipeHolder<FormingRecipe>> selected = selectedRecipe();
        if (selected.isEmpty()) {
            return FormingMenu.NO_RECIPE;
        }
        ItemStack input = inventory.getStackInSlot(INPUT);
        FormingRecipe recipe = selected.get().value();
        if (input.isEmpty()) {
            return inventory.getStackInSlot(OUTPUT).isEmpty() ? FormingMenu.NEEDS_INPUT : FormingMenu.COMPLETE;
        }
        if (!recipe.ingredient().test(input)) {
            return FormingMenu.WRONG_SHAPE;
        }
        if (input.getCount() < recipe.inputCount()) {
            return FormingMenu.INSUFFICIENT_INPUT;
        }
        if (!recipe.acceptsMaterials(input)) {
            return FormingMenu.INVALID_INPUT;
        }
        return hasOutputSpace(recipe) ? FormingMenu.READY : FormingMenu.OUTPUT_FULL;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.astratech.manual_forming");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        selectedRecipe();
        return new FormingMenu(id, playerInventory, this, data);
    }

    public void dropContents() {
        if (level != null && !level.isClientSide) {
            cancelBatch();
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
        tag.putLong("StoredFE", power.availablePower());
        if (lastFeReceiveTick != Long.MIN_VALUE) {
            tag.putLong("LastFEReceiveTick", lastFeReceiveTick);
            tag.putInt("FEReceivedThisTick", feReceivedThisTick);
        }
        if (lastStrokeTime != Long.MIN_VALUE) {
            tag.putLong("LastStrokeTime", lastStrokeTime);
        }
        if (selectedRecipe != null) {
            tag.putString("SelectedRecipe", selectedRecipe.toString());
        }
        if (activeRecipe != null) {
            tag.putString("ActiveRecipe", activeRecipe.toString());
            tag.put("ActiveInput", activeInput.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("ActiveDefinition", activeDefinition.copy());
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        power.restore(new PowerBudget.Snapshot(FE_CAPACITY,
                Math.max(0L, Math.min((long) FE_CAPACITY, tag.getLong("StoredFE")))));
        lastFeReceiveTick = tag.contains("LastFEReceiveTick") ? tag.getLong("LastFEReceiveTick") : Long.MIN_VALUE;
        feReceivedThisTick = net.minecraft.util.Mth.clamp(tag.getInt("FEReceivedThisTick"), 0, MAX_FE_RECEIVE_PER_TICK);
        cancelBatch();
        CompoundTag contents = tag.getCompound("Inventory").copy();
        contents.putInt("Size", 2);
        inventory.deserializeNBT(contents);
        selectedRecipe = ResourceLocation.tryParse(tag.getString("SelectedRecipe"));
        activeRecipe = ResourceLocation.tryParse(tag.getString("ActiveRecipe"));
        activeInput = ItemStack.of(tag.getCompound("ActiveInput"));
        activeDefinition = tag.getCompound("ActiveDefinition").copy();
        normalizeLegacyCopperInputs(registries);
        lastStrokeTime = tag.contains("LastStrokeTime") ? tag.getLong("LastStrokeTime") : Long.MIN_VALUE;
        int inputCount = activeDefinition.getInt("input_count");
        int strokes = activeDefinition.getInt("strokes");
        progress = net.minecraft.util.Mth.clamp(tag.getInt("Progress"), 0, 255);
        if (activeRecipe == null || !activeRecipe.equals(selectedRecipe) || activeInput.isEmpty()
                || inputCount < 1 || inputCount > 64 || strokes < 1 || strokes > 256 || progress >= strokes
                || !ItemStack.isSameItemSameTags(activeInput, inventory.getStackInSlot(INPUT))
                || inventory.getStackInSlot(INPUT).getCount() < inputCount) {
            cancelBatch();
        }
    }

    private void normalizeLegacyCopperInputs(RegistryAccess registries) {
        if (activeRecipe == null || !activeRecipe.getNamespace().equals("astratech")
                || !(activeRecipe.getPath().equals("forming/copper_plate") || activeRecipe.getPath().equals("forming/copper_rod"))
                || !activeInput.is(Items.COPPER_INGOT) || activeInput.hasTag()
                || !activeDefinition.getString("ingredient").equals("{\"tag\":\"c:ingots/copper\"}")) return;
        ListTag alternatives = activeDefinition.getList("ResolvedInputs", Tag.TAG_COMPOUND);
        if (alternatives.size() != 1 && alternatives.size() != 2) return;
        CompoundTag ingot = (CompoundTag) new ItemStack(Items.COPPER_INGOT).save(new CompoundTag());
        if (!ingot.equals(alternatives.getCompound(alternatives.size() - 1))) return;
        if (alternatives.size() == 2) {
            CompoundTag sample = ingot.copy();
            sample.putString("id", "astratech:copper_sample");
            if (!sample.equals(alternatives.getCompound(0))) return;
            alternatives.remove(0);
        }
        activeDefinition.putString("ingredient", "{\"tag\":\"astratech:forming_copper_ingots\"}");
    }
}
