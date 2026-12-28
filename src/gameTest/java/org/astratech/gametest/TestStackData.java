package org.astratech.gametest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.lang.reflect.Field;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import com.mojang.serialization.DynamicOps;
import net.minecraft.resources.RegistryOps;

/** Small assertions/storage helpers for the Forge 1.20.1 ItemStack NBT format. */
public final class TestStackData {
    private static final String BLOCK_ENTITY_TAG = "BlockEntityTag";

    /** Independent fixture matching the player's boiler and open condenser blueprint. */
    public static void buildSteamBoiler(GameTestHelper h, BlockPos controller, Direction front) {
        BlockPos boiler = controller.relative(front.getOpposite());
        BlockPos condenser = controller.relative(front.getOpposite(), 2);
        h.setBlock(boiler, org.astratech.registry.MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(boiler.below(), org.astratech.registry.ModContent.KILN_BRICKS.get());
        h.setBlock(boiler.above(), org.astratech.registry.ModContent.KILN_BRICKS.get());
        h.setBlock(condenser, net.minecraft.world.level.block.Blocks.CAULDRON);
        h.setBlock(condenser.below(), org.astratech.registry.ModContent.KILN_BRICKS.get());
        h.setBlock(condenser.above(), net.minecraft.world.level.block.Blocks.AIR);
    }

    private TestStackData() {
    }

    public static boolean hasBlockEntityData(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(BLOCK_ENTITY_TAG, Tag.TAG_COMPOUND);
    }

    public static CompoundTag blockEntityData(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null || !tag.contains(BLOCK_ENTITY_TAG, Tag.TAG_COMPOUND)
                ? new CompoundTag() : tag.getCompound(BLOCK_ENTITY_TAG).copy();
    }

    public static void setBlockEntityData(ItemStack stack, CompoundTag data) {
        if (data == null || data.isEmpty()) {
            CompoundTag tag = stack.getTag();
            if (tag != null) {
                tag.remove(BLOCK_ENTITY_TAG);
                clearIfEmpty(stack, tag);
            }
            return;
        }
        stack.getOrCreateTag().put(BLOCK_ENTITY_TAG, data.copy());
    }

    public static void setCustomName(ItemStack stack, Component name) {
        stack.setHoverName(name);
    }

    public static boolean isPlain(ItemStack stack) {
        return !stack.hasTag() || stack.getTag().isEmpty();
    }

    public static boolean sameItemSameData(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameTags(first, second);
    }

    public static <T extends BlockEntity> T getBlockEntity(GameTestHelper helper, BlockPos pos) {
        @SuppressWarnings("unchecked")
        T result = (T) helper.getBlockEntity(pos);
        return result;
    }

    /** Legacy equivalent of the later ItemStack transmutation helper: preserve NBT, change only the item and count. */
    public static ItemStack transmuteCopy(ItemStack source, ItemLike target) {
        return transmuteCopy(source, target, source.getCount());
    }

    /** Legacy equivalent of the later ItemStack transmutation helper with an explicit count. */
    public static ItemStack transmuteCopy(ItemStack source, ItemLike target, int count) {
        ItemStack result = new ItemStack(target, count);
        if (source.hasTag()) result.setTag(source.getTag().copy());
        return result;
    }

    /** Reads the 1.20.1 legacy item NBT representation. */
    public static ItemStack load(CompoundTag tag) {
        return tag == null ? ItemStack.EMPTY : ItemStack.of(tag.copy());
    }

    /** Exposes the embedded test channel without depending on the later packet-listener accessor. */
    public static io.netty.channel.embedded.EmbeddedChannel channel(ServerPlayer player) {
        try {
            Field field = player.connection.getClass().getDeclaredField("connection");
            field.setAccessible(true);
            return (io.netty.channel.embedded.EmbeddedChannel) ((Connection) field.get(player.connection)).channel();
        } catch (ReflectiveOperationException | ClassCastException exception) {
            throw new IllegalStateException("The GameTest player does not use an embedded server channel", exception);
        }
    }

    public static <T> T capability(Level level, Capability<T> capability, BlockPos pos, Direction side) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return null;
        LazyOptional<T> optional = entity.getCapability(capability, side);
        return optional.orElse(null);
    }

    /** Installs a real Forge 1.20.1 block-entity capability at a test fixture position. */
    public static void setEnergyCapability(Level level, BlockPos pos, IEnergyStorage storage) {
        BlockState state = net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState();
        level.setBlock(pos, state, net.minecraft.world.level.block.Block.UPDATE_ALL);
        level.setBlockEntity(new EnergyCapabilityBlockEntity(pos, state, storage));
    }

    private static final class EnergyCapabilityBlockEntity extends BlockEntity {
        private final LazyOptional<IEnergyStorage> energy;

        private EnergyCapabilityBlockEntity(BlockPos pos, BlockState state, IEnergyStorage storage) {
            super(BlockEntityType.CHEST, pos, state);
            energy = LazyOptional.of(() -> storage);
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
            return capability == ForgeCapabilities.ENERGY ? energy.cast() : super.getCapability(capability, side);
        }

        @Override
        public void invalidateCaps() {
            energy.invalidate();
            super.invalidateCaps();
        }
    }

    public static CompoundTag save(ItemStack stack) {
        return stack.save(new CompoundTag());
    }

    public static <T> RegistryOps<T> registryOps(RegistryAccess registries, DynamicOps<T> ops) {
        return RegistryOps.create(ops, registries);
    }

    /** Reads the legacy written-book pages as their actual JSON components. */
    public static List<Component> writtenBookPages(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("pages", Tag.TAG_LIST)) return List.of();
        ListTag pages = tag.getList("pages", Tag.TAG_STRING);
        List<Component> result = new ArrayList<>(pages.size());
        for (int index = 0; index < pages.size(); index++) {
            Component page = Component.Serializer.fromJson(pages.getString(index));
            result.add(page == null ? Component.empty() : page);
        }
        return List.copyOf(result);
    }

    /** Legacy 1.20.1 enchantment view with the later component API's getLevel surface. */
    public static final class Enchantments {
        private final Map<Enchantment, Integer> values;

        private Enchantments(Map<Enchantment, Integer> values) {
            this.values = Map.copyOf(values);
        }

        public boolean isEmpty() {
            return values.isEmpty();
        }

        public int getLevel(Holder<Enchantment> holder) {
            return values.getOrDefault(holder.value(), 0);
        }
    }

    public static Enchantments ordinaryEnchantments(ItemStack stack) {
        return new Enchantments(new HashMap<>(EnchantmentHelper.deserializeEnchantments(stack.getEnchantmentTags())));
    }

    public static Enchantments storedEnchantments(ItemStack stack) {
        return new Enchantments(new HashMap<>(EnchantmentHelper.deserializeEnchantments(
                EnchantedBookItem.getEnchantments(stack))));
    }

    private static void clearIfEmpty(ItemStack stack, CompoundTag tag) {
        if (tag.isEmpty()) stack.setTag(null);
    }
}
