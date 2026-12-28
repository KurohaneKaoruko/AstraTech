package org.astratech.content.electrochemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Recirculating alkaline scrubber. Only CO2 consumed at the liquid interface leaves the dry stream. */
public final class SteamFlueContactProcess {
    static final String MODEL = "dry_steam_flue_carbonate_v1";
    public static final int WORK_TICKS = 120;
    public static final int FE_PER_TICK = 1;
    public static final int REQUIRED_FE = WORK_TICKS * FE_PER_TICK;
    public static final long REACTED_CO2 = 44_000L;
    private static final long NITROGEN_PER_CHARGE = SteamEngineProcess.NITROGEN_PER_WORK * SteamEngineProcess.WORK_PER_CHARGE;
    private static final long CO2_PER_CHARGE = SteamEngineProcess.CARBON_DIOXIDE_PER_WORK * SteamEngineProcess.WORK_PER_CHARGE;
    private static final MaterialIdentity NITROGEN = MaterialDefinitions.pureElement("nitrogen");

    private SteamFlueContactProcess() { }

    private record Stream(MaterialLedger nitrogen, MaterialLedger co2) { }

    /** The unchanged nitrogen inventory identifies the number of charges. Reconstruct the expected
     *  complementary lot solely for validation. Only the actual incoming lots enter the reaction. */
    private static Stream assay(ItemStack stack, boolean output) {
        if (stack == null || stack.getCount() != 1) throw new IllegalArgumentException("Expected a single gas batch");
        MaterialLedger gas = ImpurityMaterials.requireContents(stack);
        if (!ItemStack.matches(stack, ImpurityMaterials.create(gas))) throw new IllegalArgumentException("Noncanonical flue carrier");
        MaterialLedger nitrogen = MaterialLedger.EMPTY, co2 = MaterialLedger.EMPTY;
        for (var entry : gas.amountsMicrograms().entrySet()) {
            MaterialLot lot = entry.getKey();
            if (lot.identity().equals(NITROGEN)) nitrogen = nitrogen.plus(MaterialLedger.of(lot, entry.getValue()));
            else if (lot.identity().equals(MaterialCatalog.CARBON_DIOXIDE)) co2 = co2.plus(MaterialLedger.of(lot, entry.getValue()));
            else throw new IllegalArgumentException("Unknown constituent in dry steam exhaust");
        }
        long charges = nitrogen.totalMicrograms() / NITROGEN_PER_CHARGE;
        if (charges < 1 || charges > SteamEngineBlockEntity.EXHAUST_LIMIT || !nitrogen.equals(MaterialLedger.of(MaterialLot.fixed(NITROGEN),
                charges * NITROGEN_PER_CHARGE))) throw new IllegalArgumentException("Incorrect nitrogen inventory");
        long original = CO2_PER_CHARGE * charges;
        long removed = original - co2.totalMicrograms();
        if (removed < 0 || removed % REACTED_CO2 != 0 || (output ? removed == 0 : co2.totalMicrograms() < REACTED_CO2)) {
            throw new IllegalArgumentException("Not a usable steam charge or complementary tail");
        }
        MaterialLedger reference = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.CARBON_DIOXIDE, CO2_PER_CHARGE)
                .times(charges).partition(removed).remainder();
        if (!co2.equals(reference)) throw new IllegalArgumentException("Unexpected carbon dioxide lot");
        return new Stream(nitrogen, co2);
    }

    public static boolean accepts(ItemStack stack) {
        try { assay(stack, false); return true; }
        catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) { return false; }
    }

    static boolean isTail(ItemStack stack) {
        try { assay(stack, true); return true; }
        catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) { return false; }
    }

    public static Plan prepare(ItemStack liquor, ItemStack gas) {
        Stream stream = assay(gas, false);
        MaterialLedger.Partition cut = stream.co2().partition(REACTED_CO2);
        var reaction = ElectrochemistryProcess.carbonate(liquor, cut.portion());
        ItemStack tail = ImpurityMaterials.create(stream.nitrogen().plus(cut.remainder()));
        if (!isTail(tail)) throw new IllegalArgumentException("The complementary gas would be unusable");
        return new Plan(liquor, gas, cut.portion(), reaction, tail);
    }

    public static final class Plan {
        private final ItemStack liquor, gas, solution, tail, remainder;
        private final MaterialLedger reacted;
        private final MaterialProcessDefinition definition;

        private Plan(ItemStack liquor, ItemStack gas, MaterialLedger reacted,
                     ElectrochemistryProcess.Carbonation reaction, ItemStack tail) {
            this.liquor = liquor.copy();
            this.gas = gas.copy();
            this.reacted = reacted;
            this.solution = reaction.solution().copy();
            this.tail = tail.copy();
            this.remainder = reaction.remainder().copy();
            List<MaterialLedger> products = new ArrayList<>();
            products.add(ElectrochemistryProcess.read(solution));
            products.add(ImpurityMaterials.requireContents(tail));
            if (!remainder.isEmpty()) products.add(ElectrochemistryProcess.read(remainder));
            definition = new MaterialProcessDefinition(ElectrochemistryMaterials.id("steam_flue_carbonation"),
                    ElectrochemistryProcess.read(liquor).plus(ImpurityMaterials.requireContents(gas)), products,
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, WORK_TICKS);
        }

        public MaterialProcessDefinition definition() { return definition; }
        public List<ItemStack> inputs() { return List.of(liquor.copy(), gas.copy()); }
        public List<ItemStack> products() { return List.of(solution.copy(), tail.copy()); }
        public List<ItemStack> remainders() { return List.of(remainder.copy(), ItemStack.EMPTY); }
        public ItemStack tail() { return tail.copy(); }
        public MaterialLedger reacted() { return reacted; }

        public CompoundTag snapshot() {
            CompoundTag state = new CompoundTag();
            state.putString("Model", MODEL);
            state.put("Definition", definition.fingerprint());
            state.putInt("Duration", WORK_TICKS);
            state.putInt("RequiredFe", REQUIRED_FE);
            state.put("Liquor", liquor.save(new CompoundTag()));
            state.put("MixedFeed", gas.save(new CompoundTag()));
            state.put("Reacted", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, reacted).result().orElseThrow());
            state.put("Solution", solution.save(new CompoundTag()));
            state.put("TailGas", tail.save(new CompoundTag()));
            if (!remainder.isEmpty()) state.put("LiquorRemainder", remainder.save(new CompoundTag()));
            return state;
        }
    }
}
