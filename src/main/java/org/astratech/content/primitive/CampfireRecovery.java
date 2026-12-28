package org.astratech.content.primitive;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.critereon.EnchantmentPredicate;
import net.minecraft.advancements.critereon.ItemPredicate;
import net.minecraft.advancements.critereon.MinMaxBounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.VanillaPackResources;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.storage.loot.Deserializers;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.Serializer;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.functions.SetItemCountFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.ExplosionCondition;
import net.minecraft.world.level.storage.loot.predicates.MatchTool;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.LootTableLoadEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.registry.DeferredRegister;

/** A newly placed, uncharred frame can be lifted intact. Cooking and ignition do not carbonize it. */
final class CampfireRecovery implements LootItemFunction {
    private static final String KEY = "astratech:recover_campfire_frame";
    private static final String NAME = "astratech:campfire_anvil";
    private static final ResourceLocation TABLE = ResourceLocation.withDefaultNamespace("blocks/campfire");
    private static final ResourceLocation FILE = ResourceLocation.withDefaultNamespace("loot_tables/blocks/campfire.json");
    private static final DeferredRegister<LootItemFunctionType> FUNCTIONS = DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, "astratech");
    private static final java.util.function.Supplier<LootItemFunctionType> TYPE = FUNCTIONS.register("recover_campfire_frame",
            () -> new LootItemFunctionType(new FrameSerializer()));
    private static final CampfireRecovery INSTANCE = new CampfireRecovery();

    private record Attempt(long tick, InteractionHand hand, ItemStack original, BlockPos hit, BlockPos adjacent) { }
    private static final Map<Player, Attempt> attempts = new WeakHashMap<>();

    private CampfireRecovery() { }

    static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, CampfireRecovery::onLootTable);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, CampfireRecovery::onClick);
    }

    // Forge restores the original stack before EntityPlaceEvent, which does not itself carry a hand.
    // An unrelated named or modded frame in the other hand must not decide the result.
    private static void onClick(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (player.level().isClientSide) return;
        attempts.remove(player);
        if (event.isCanceled() || event.getUseItem() == Event.Result.DENY || !PrimitiveStartConfig.appliesTo(player)) return;
        var held = event.getItemStack();
        if (!ordinaryFrame(held)) return;
        var hit = event.getHitVec();
        attempts.put(player, new Attempt(player.level().getGameTime(), event.getHand(), held,
                hit.getBlockPos(), hit.getBlockPos().relative(hit.getDirection())));
    }

    static void mark(BlockEvent.EntityPlaceEvent event, Player player) {
        var click = attempts.remove(player);
        if (click == null || click.tick() != player.level().getGameTime() || event.getLevel() != player.level()
                || player.getItemInHand(click.hand()) != click.original() || !ordinaryFrame(click.original())
                || !(event.getPos().equals(click.hit()) || event.getPos().equals(click.adjacent()))
                || !(event.getLevel().getBlockEntity(event.getPos()) instanceof CampfireBlockEntity fire)
                || fire.getType() != BlockEntityType.CAMPFIRE || !fire.getBlockState().is(Blocks.CAMPFIRE)) return;
        var data = fire.getPersistentData();
        if (data.contains(KEY) || data.contains(NAME)) return;
        if (click.original().hasTag()) data.put(NAME, click.original().getTag().copy());
        data.putBoolean(KEY, true);
        fire.setChanged();
    }

    // A real anvil writes RepairCost=0 even after the player clears the custom name. Compare the
    // entire stack against the canonical output, including Forge caps. Never parse unbounded text or
    // accept a styled name, lore, BlockEntityTag, attached item properties, or arbitrary payload.
    private static boolean ordinaryFrame(ItemStack frame) {
        if (!frame.is(Items.CAMPFIRE) || frame.getCount() > frame.getMaxStackSize()) return false;
        if (!frame.hasTag()) return MaterialProfiles.isUnmodifiedFeed(frame);
        var tag = frame.getTag();
        if (!tag.contains("RepairCost", Tag.TAG_INT) || tag.getInt("RepairCost") != 0) return false;
        var vanilla = new ItemStack(Items.CAMPFIRE);
        vanilla.setRepairCost(0);
        if (frame.hasCustomHoverName()) {
            if (tag.getCompound("display").getString("Name").length() > 384) return false;
            // Vanilla's name parser removes malformed names. Only inspect a copy.
            var name = frame.copy().getHoverName().getString();
            if (name.isBlank() || name.length() > AnvilMenu.MAX_NAME_LENGTH || !name.equals(SharedConstants.filterText(name))) return false;
            vanilla.setHoverName(Component.literal(name));
        }
        return ItemStack.isSameItemSameTags(frame, vanilla);
    }

    // Work inside the original pool, before any global loot modifiers can append indistinguishable
    // stacks. Forge omits the event for user data packs. Also reject a changed pool or replacement table.
    static void onLootTable(LootTableLoadEvent event) {
        var table = event.getTable();
        if (!TABLE.equals(event.getName()) || table == null || !TABLE.equals(table.getLootTableId()) || table.isFrozen()) return;
        var original = table.getPool("main");
        if (original == null || original.isFrozen()) return;
        var stock = vanillaPool();
        try {
            var json = Deserializers.createLootTableSerializer().create();
            if (!json.toJsonTree(original, LootPool.class).equals(json.toJsonTree(stock.build(), LootPool.class))) return;
        } catch (RuntimeException unsupportedEntry) {
            // A foreign pool may own a custom non-serializable entry. Preserve it as-is.
            return;
        }
        var recovery = stock.apply(() -> INSTANCE).build();
        table.removePool("main");
        table.addPool(recovery);
    }

    private static LootPool.Builder vanillaPool() {
        var silk = MatchTool.toolMatches(ItemPredicate.Builder.item()
                .hasEnchantment(new EnchantmentPredicate(Enchantments.SILK_TOUCH, MinMaxBounds.Ints.atLeast(1))));
        return LootPool.lootPool().name("main").setRolls(ConstantValue.exactly(1))
                .add(LootItem.lootTableItem(Items.CAMPFIRE).when(silk)
                        .otherwise(LootItem.lootTableItem(Items.CHARCOAL).when(ExplosionCondition.survivesExplosion())
                                .apply(SetItemCountFunction.setCount(ConstantValue.exactly(2)))));
    }

    @Override public ItemStack apply(ItemStack drop, LootContext context) {
        if (!PrimitiveStartConfig.enabled() || !(drop.is(Items.CHARCOAL) && drop.getCount() == 2
                || drop.is(Items.CAMPFIRE) && drop.getCount() == 1) || !MaterialProfiles.isUnmodifiedFeed(drop)
                || !context.hasVisitedElement(LootContext.createVisitedEntry(context.getResolver().getLootTable(TABLE)))) return drop;
        var state = context.getParamOrNull(LootContextParams.BLOCK_STATE);
        var origin = context.getParamOrNull(LootContextParams.ORIGIN);
        if (state == null || !state.is(Blocks.CAMPFIRE) || origin == null
                || context.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof Player p && !PrimitiveStartConfig.appliesTo(p)
                || !(context.getParamOrNull(LootContextParams.BLOCK_ENTITY) instanceof CampfireBlockEntity fire)
                || fire.getType() != BlockEntityType.CAMPFIRE || fire.getLevel() != context.getLevel()
                || !fire.getBlockPos().equals(BlockPos.containing(origin)) || !fire.getBlockState().is(Blocks.CAMPFIRE)) return drop;
        var data = fire.saveWithoutMetadata().getCompound("ForgeData");
        if (!data.contains(KEY, Tag.TAG_BYTE) || data.getByte(KEY) != 1) return drop;
        var resource = context.getLevel().getServer().getResourceManager().getResource(FILE).orElse(null);
        if (resource == null || resource.source().getClass() != VanillaPackResources.class
                || !resource.isBuiltin() || !"vanilla".equals(resource.sourcePackId())) return drop;
        var frame = new ItemStack(Items.CAMPFIRE);
        if (data.contains(NAME)) {
            if (!data.contains(NAME, Tag.TAG_COMPOUND) || data.getCompound(NAME).isEmpty()) return drop;
            frame.setTag(data.getCompound(NAME).copy());
            if (!ordinaryFrame(frame)) return drop;
        }
        return frame;
    }

    @Override public Set<LootContextParam<?>> getReferencedContextParams() {
        return Set.of(LootContextParams.BLOCK_STATE, LootContextParams.BLOCK_ENTITY, LootContextParams.ORIGIN, LootContextParams.THIS_ENTITY);
    }

    @Override public LootItemFunctionType getType() { return TYPE.get(); }

    private static final class FrameSerializer implements Serializer<CampfireRecovery> {
        @Override public void serialize(JsonObject target, CampfireRecovery function, JsonSerializationContext context) { }
        @Override public CampfireRecovery deserialize(JsonObject source, JsonDeserializationContext context) { return INSTANCE; }
    }
}
