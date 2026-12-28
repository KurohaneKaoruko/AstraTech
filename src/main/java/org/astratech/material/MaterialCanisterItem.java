package org.astratech.material;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** A single solid lot. The shell stays with the player, including on the last withdrawal. */
public final class MaterialCanisterItem extends Item {
    private static final ResourceLocation ID = ResourceLocation.parse("astratech:material_canister");
    private static final long GRAM = StandardMaterials.GRAM_MICROGRAMS;
    private static final long KILOGRAM = StandardMaterials.KILOGRAM_MICROGRAMS;
    public static final long CAPACITY = 64 * KILOGRAM;
    private static final Set<MaterialIdentity> SOLIDS = org.astratech.content.element.ElementCatalog.all().stream()
            .filter(element -> element.phase() == org.astratech.content.element.ElementPhase.SOLID)
            .map(element -> MaterialDefinitions.pureElement(element.materialId())).collect(java.util.stream.Collectors.toUnmodifiableSet());

    public MaterialCanisterItem(Properties properties) {
        super(properties);
    }

    static MaterialComposition grossComposition(MaterialLedger contents) {
        return MaterialProfiles.findKnownItem(ID).orElseThrow().plus(contents.elementalComposition());
    }

    /** A default empty shell is valid. Reject incomplete, modified or non-dispensable payloads intact. */
    public static Optional<MaterialLedger> contents(ItemStack stack) {
        if (!(stack.getItem() instanceof MaterialCanisterItem) || stack.getCount() != 1) return Optional.empty();
        if (!stack.hasTag()) return Optional.of(MaterialLedger.EMPTY);
        MaterialLedger load = MaterialStackData.get(stack, MaterialComponents.CONTAINED_MATERIAL);
        MaterialComposition gross = MaterialStackData.get(stack, MaterialComponents.COMPOSITION);
        if (load == null || gross == null || stack.getTag().getAllKeys().size() != 2
                || load.amountsMicrograms().size() != 1) return Optional.empty();
        MaterialLot lot = load.amountsMicrograms().keySet().iterator().next();
        long mass = load.totalMicrograms();
        long unit = mass % KILOGRAM == 0 ? KILOGRAM : GRAM;
        if (!SOLIDS.contains(lot.identity()) || mass > CAPACITY || mass % GRAM != 0
                || !MaterialDefinitions.validAmount(lot, unit) || !gross.equals(grossComposition(load))) {
            return Optional.empty();
        }
        return Optional.of(load);
    }

    private ItemStack canister(MaterialLot lot, long mass) {
        ItemStack result = new ItemStack(this);
        if (mass > 0) {
            MaterialLedger load = MaterialLedger.of(lot, mass);
            MaterialStackData.set(result, MaterialComponents.CONTAINED_MATERIAL, load);
            MaterialStackData.set(result, MaterialComponents.COMPOSITION, grossComposition(load));
        }
        return result;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (!held.is(this) || !player.isAlive() || player.isSpectator() || player.level() != level) {
            return InteractionResultHolder.fail(held);
        }
        InteractionHand other = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack material = player.getItemInHand(other);
        var load = contents(held);
        if (load.isEmpty()) return rejected(player, held, "tooltip.astratech.canister.invalid");
        MaterialLedger stored = load.get();
        Exchange exchange;
        if (player.isShiftKeyDown()) {
            if (stored.totalMicrograms() == 0) return rejected(player, held, "message.astratech.canister.empty");
            if (!material.isEmpty()) return rejected(player, held, "tooltip.astratech.canister.unload");
            exchange = unload(stored);
        } else {
            FillPlan plan = planFill(stored, material);
            if (plan.exchange() == null) return rejected(player, held, plan.rejection());
            exchange = plan.exchange();
        }
        if (level.isClientSide) return InteractionResultHolder.success(held);

        // ServerPlayerGameMode installs the returned stack in the used hand and syncs both slots.
        player.setItemInHand(other, exchange.material());
        return InteractionResultHolder.consume(exchange.canister());
    }

    private static boolean canonicalUnit(ItemStack material, MaterialLot lot) {
        ItemStack expected = StandardMaterials.isKilogramItem(material.getItem())
                ? StandardMaterials.kilogram(lot) : StandardMaterials.gram(lot);
        // Older standard units predate the optional particle annotation.
        if (!MaterialStackData.has(material, MaterialComponents.STANDARD_PARTICLE_COUNT)) {
            MaterialStackData.remove(expected, MaterialComponents.STANDARD_PARTICLE_COUNT);
        }
        return material.getCount() <= expected.getMaxStackSize() && ItemStack.isSameItemSameTags(MaterialForms.rehouse(material), expected);
    }

    public static Optional<Exchange> prepareFill(ItemStack container, ItemStack material) {
        if (!(container.getItem() instanceof MaterialCanisterItem canister)) return Optional.empty();
        return contents(container).map(stored -> canister.planFill(stored, material).exchange());
    }

    private FillPlan planFill(MaterialLedger stored, ItemStack material) {
        MaterialLot lot = StandardMaterials.lot(material).orElse(null);
        if (lot == null || !SOLIDS.contains(lot.identity()) || !canonicalUnit(material, lot)) {
            return new FillPlan(null, "tooltip.astratech.canister.fill");
        }
        if (!stored.amountsMicrograms().isEmpty() && !stored.amountsMicrograms().containsKey(lot)) {
            return new FillPlan(null, "message.astratech.canister.mismatch");
        }
        long unit = StandardMaterials.unitMass(material.getItem());
        long mass = stored.totalMicrograms();
        int moved = (int) Math.min(material.getCount(), (CAPACITY - mass) / unit);
        if (moved == 0) return new FillPlan(null, "message.astratech.canister.full");
        ItemStack remaining = material.copyWithCount(material.getCount() - moved);
        return new FillPlan(new Exchange(canister(lot, mass + moved * unit), remaining), null);
    }

    private record FillPlan(Exchange exchange, String rejection) { }

    private Exchange unload(MaterialLedger stored) {
        MaterialLot lot = stored.amountsMicrograms().keySet().iterator().next();
        long mass = stored.totalMicrograms();
        long unit = mass >= KILOGRAM ? KILOGRAM : GRAM;
        ItemStack output = unit == KILOGRAM ? StandardMaterials.kilogram(lot) : StandardMaterials.gram(lot);
        int moved = (int) Math.min(output.getMaxStackSize(), mass / unit);
        output.setCount(moved);
        return new Exchange(canister(lot, mass - moved * unit), output);
    }

    private InteractionResultHolder<ItemStack> rejected(Player player, ItemStack held, String reason) {
        if (!player.level().isClientSide) {
            player.displayClientMessage(Component.translatable(reason), true);
        }
        return InteractionResultHolder.fail(held);
    }

    @Override
    public Component getName(ItemStack stack) {
        var load = contents(stack);
        if (load.isEmpty()) return Component.translatable("item.astratech.material_canister.unknown");
        var lots = load.get().amountsMicrograms();
        if (lots.isEmpty()) return super.getName(stack);
        return Component.translatable("item.astratech.material_canister.filled",
                MaterialNames.material(lots.keySet().iterator().next().identity()));
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        var load = contents(stack);
        if (load.isEmpty()) {
            tooltip.add(Component.translatable("tooltip.astratech.canister.invalid").withStyle(ChatFormatting.RED));
            return;
        }
        long mass = load.get().totalMicrograms();
        tooltip.add(Component.translatable("tooltip.astratech.canister.amount",
                BigDecimal.valueOf(mass, 9).stripTrailingZeros().toPlainString()).withStyle(ChatFormatting.AQUA));
        if (mass < CAPACITY) tooltip.add(Component.translatable("tooltip.astratech.canister.fill"));
        if (mass > 0) {
            tooltip.add(Component.translatable("tooltip.astratech.canister.unload"));
            tooltip.add(Component.translatable("tooltip.astratech.canister.machine").withStyle(ChatFormatting.GRAY));
        }
    }

    public record Exchange(ItemStack canister, ItemStack material) { }
}
