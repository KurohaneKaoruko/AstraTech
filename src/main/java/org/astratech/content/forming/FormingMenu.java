package org.astratech.content.forming;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.astratech.content.engineering.FormingTools;

public final class FormingMenu extends AbstractContainerMenu {
    public static final int APPLY_STROKE = 0;
    public static final int SELECT_RECIPE_BASE = 1;
    public static final int PROGRESS = 0;
    public static final int STROKES = 1;
    public static final int SELECTED = 2;
    public static final int STATUS = 3;
    public static final int DATA_COUNT = 4;
    public static final int READY = 0;
    public static final int NEEDS_INPUT = 1;
    public static final int INVALID_INPUT = 2;
    public static final int OUTPUT_FULL = 3;
    public static final int NO_RECIPE = 4;
    public static final int INSUFFICIENT_INPUT = 5;
    public static final int WRONG_SHAPE = 6;
    public static final int COMPLETE = 7;
    private static final int PLAYER_START = 2;
    private static final int HOTBAR_START = 29;
    private static final int PLAYER_END = 38;

    private final Level level;
    private final FormingBlockEntity press;
    private final ContainerData data;
    private final DataSlot multiplier;

    /** The client gets authoritative slots and work state through the ordinary menu synchronization. */
    public FormingMenu(int id, Inventory playerInventory) {
        this(id, playerInventory, null, new SimpleContainerData(DATA_COUNT));
    }

    FormingMenu(int id, Inventory playerInventory, FormingBlockEntity press, ContainerData data) {
        super(FormingContent.FORMING_MENU.get(), id);
        this.level = playerInventory.player.level();
        this.press = press;
        this.data = data;
        this.multiplier = press == null ? DataSlot.standalone() : new DataSlot() {
            @Override
            public int get() {
                return FormingTools.strokeMultiplier(playerInventory.player.getOffhandItem());
            }

            @Override
            public void set(int value) {
            }
        };
        checkContainerDataCount(data, DATA_COUNT);
        ItemStackHandler inventory = press == null ? new ItemStackHandler(2) : press.menuInventory();
        addSlot(new SlotItemHandler(inventory, FormingBlockEntity.INPUT, 35, 52) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return recipes().stream().anyMatch(holder -> holder.value().acceptsInput(stack));
            }

            @Override
            public void setChanged() {
                super.setChanged();
                if (press != null) {
                    press.inputChanged();
                    press.setChanged();
                }
            }
        });
        addSlot(new SlotItemHandler(inventory, FormingBlockEntity.OUTPUT, 125, 52) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }

            @Override
            public void setChanged() {
                super.setChanged();
                if (press != null) {
                    press.setChanged();
                }
            }
        });
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9, 8 + column * 18, 142 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 8 + column * 18, 200));
        }
        addDataSlots(data);
        addDataSlot(multiplier);
    }

    public FormingBlockEntity press() {
        return press;
    }

    public List<RecipeHolder<FormingRecipe>> recipes() {
        return level.getRecipeManager().getAllRecipesFor(FormingContent.FORMING_RECIPE.get()).stream()
                .map(RecipeHolder::of).sorted(Comparator.comparing(holder -> holder.id().toString())).toList();
    }

    public int progress() {
        return data.get(PROGRESS);
    }

    public int strokes() {
        return data.get(STROKES);
    }

    public int selectedIndex() {
        return data.get(SELECTED);
    }

    public int status() {
        return data.get(STATUS);
    }

    public int strokeMultiplier() {
        return net.minecraft.util.Mth.clamp(multiplier.get(), 1, 2);
    }

    public Optional<RecipeHolder<FormingRecipe>> selectedRecipe() {
        List<RecipeHolder<FormingRecipe>> recipes = recipes();
        int selected = selectedIndex();
        return selected >= 0 && selected < recipes.size() ? Optional.of(recipes.get(selected)) : Optional.empty();
    }

    @Override
    public boolean stillValid(Player player) {
        return press == null ? level.isClientSide : !press.isRemoved() && press.getLevel() == player.level()
                && level.getBlockEntity(press.getBlockPos()) == press
                && level.getBlockState(press.getBlockPos()).is(FormingContent.MANUAL_FORMING_PRESS.get())
                && player.distanceToSqr(press.getBlockPos().getX() + 0.5, press.getBlockPos().getY() + 0.5,
                        press.getBlockPos().getZ() + 0.5) <= 64.0;
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (level.isClientSide || press == null || player.containerMenu != this || !stillValid(player)) {
            return false;
        }
        boolean handled = button == APPLY_STROKE ? press.applyStroke(player)
                : button >= SELECT_RECIPE_BASE && press.selectRecipe(player, button - SELECT_RECIPE_BASE);
        if (handled) {
            broadcastChanges();
        }
        return handled;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, index == FormingBlockEntity.OUTPUT)) {
                return ItemStack.EMPTY;
            }
        } else if (slots.get(FormingBlockEntity.INPUT).mayPlace(stack)) {
            if (!moveItemStackTo(stack, FormingBlockEntity.INPUT, FormingBlockEntity.INPUT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index < HOTBAR_START) {
            if (!moveItemStackTo(stack, HOTBAR_START, PLAYER_END, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(stack, PLAYER_START, HOTBAR_START, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, stack);
        return original;
    }
}
