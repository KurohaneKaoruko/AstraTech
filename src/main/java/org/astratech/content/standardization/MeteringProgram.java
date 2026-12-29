package org.astratech.content.standardization;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.electrochemistry.engineering.QuartzGlassProcess;
import org.astratech.content.electrochemistry.engineering.MineralLiningProcess;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

/** Fixed stops on the metering head. Every cut is made from the actual input, including its rounding tail. */
public enum MeteringProgram implements ScaleSetting {
    ABSORBER(MaterialCatalog.WATER, 198_000L - 2 * WetGasBatchPackets.WATER_PER_GAS_DOSE, ThermalWaterPackets.COOLANT_MICROGRAMS),
    BRINE(MaterialCatalog.WATER, BrineSeparation.WATER_MICROGRAMS),
    STEAM(MaterialCatalog.WATER, SteamEngineProcess.WATER_PER_CHARGE),
    CHARCOAL(MaterialCatalog.CHARCOAL_MIX, SteamEngineProcess.FUEL_PER_CHARGE),
    SALT(MaterialCatalog.SODIUM_CHLORIDE, BrineSeparation.SALT_MICROGRAMS),
    CALCITE(MaterialCatalog.CALCIUM_CARBONATE, 100_000L),
    ELECTRODE(MaterialCatalog.WATER, 18_000_000L),
    FLOW_TEST(MaterialCatalog.WATER, 1_000_000_000L),
    CERAMIC(MaterialCatalog.WATER, 18_000_000_000L),
    VESSEL(MaterialCatalog.WATER, 72_000_000_000L),
    SOLVENT(MaterialCatalog.WATER, ABSORBER.first),
    QUARTZ(MaterialCatalog.QUARTZ, MaterialDefinitions.formulaBasisMicrograms(MaterialCatalog.QUARTZ).orElseThrow()),
    CARBON(MaterialDefinitions.pureElement("carbon"), 24 * StandardMaterials.GRAM_MICROGRAMS),
    MOTHER(ElectrochemistryMaterials.PREPARED_BRINE, SolarCrystallizationProcess.DOSE_MICROGRAMS),
    GLASS_QUARTZ(MaterialCatalog.QUARTZ, QuartzGlassProcess.CHARGE_MICROGRAMS),
    LINING_QUARTZ(MaterialCatalog.QUARTZ, MineralLiningProcess.QUARTZ_MICROGRAMS),
    LINING_ALUMINA(MaterialCatalog.ALUMINIUM_OXIDE, MineralLiningProcess.ALUMINA_MICROGRAMS),
    CASTING_COPPER(RecoveredCopperCastingProcess.COPPER, RecoveredCopperCastingProcess.CHARGE_MICROGRAMS),
    CHARCOAL_32(MaterialCatalog.CHARCOAL_MIX, 32 * SteamEngineProcess.FUEL_PER_CHARGE),
    CHARCOAL_40(MaterialCatalog.CHARCOAL_MIX, 40 * SteamEngineProcess.FUEL_PER_CHARGE),
    WASH_WATER(MaterialCatalog.WATER, 1_000_000_000_000L),
    CERAMIC_KAOLINITE(org.astratech.content.geology.ores.MineralDeposits.phase("kaolinite"), 774_000_000_000L),
    CERAMIC_METAKAOLIN(org.astratech.content.geology.ores.MineralDeposits.phase("metakaolin"), 666_000_000_000L),
    CERAMIC_MULLITE(org.astratech.content.geology.ores.MineralDeposits.phase("mullite"), 426_000_000_000L),
    CERAMIC_SILICA(MaterialCatalog.SILICON_DIOXIDE, 201_000_000_000L),
    PORCELAIN_KAOLIN(org.astratech.content.geology.ores.MineralDeposits.phase("kaolinite"), 774_000_000L),
    PORCELAIN_QUARTZ(MaterialCatalog.SILICON_DIOXIDE, 360_000_000L),
    PORCELAIN_FELDSPAR(org.astratech.content.geology.ores.MineralDeposits.phase("orthoclase"), 278_000_000L),
    PORCELAIN_WATER(MaterialCatalog.WATER, 90_000_000L),
    ALUMINIUM_CRYOLITE(org.astratech.content.aluminium.AluminiumProcess.CRYOLITE, org.astratech.content.aluminium.AluminiumProcess.CRYOLITE_MASS),
    ALUMINIUM_FLUORIDE(org.astratech.content.aluminium.AluminiumProcess.ALUMINIUM_FLUORIDE, org.astratech.content.aluminium.AluminiumProcess.FLUORIDE_MASS),
    ALUMINIUM_ALUMINA(MaterialCatalog.ALUMINIUM_OXIDE, org.astratech.content.aluminium.AluminiumProcess.ALUMINA_MASS),
    ALUMINIUM_CASTING(org.astratech.content.aluminium.AluminiumProcess.ALUMINIUM, org.astratech.content.aluminium.AluminiumProcess.WIRE_ROD_MASS),
    BATTERY_GRID(org.astratech.content.batteries.LeadAcidMaterials.LEAD, org.astratech.content.batteries.LeadAcidMaterials.GRID_MASS),
    BATTERY_QUARTZ(MaterialCatalog.QUARTZ, org.astratech.content.batteries.LeadAcidMaterials.SEPARATOR_MASS + org.astratech.content.batteries.LeadAcidMaterials.VESSEL_MASS),
    BATTERY_OXIDE(org.astratech.content.batteries.LeadAcidMaterials.LEAD_OXIDE, org.astratech.content.batteries.LeadAcidMaterials.OXIDE_MASS),
    BATTERY_PASTE_ACID(org.astratech.content.batteries.LeadAcidMaterials.SULFURIC_ACID, org.astratech.content.batteries.LeadAcidMaterials.PASTE_ACID_MASS),
    BATTERY_PASTE_WATER(MaterialCatalog.WATER, org.astratech.content.batteries.LeadAcidMaterials.PASTE_WATER_MASS),
    BATTERY_FILL_ACID(org.astratech.content.batteries.LeadAcidMaterials.SULFURIC_ACID, org.astratech.content.batteries.LeadAcidMaterials.FILL_ACID_MASS),
    BATTERY_FILL_WATER(MaterialCatalog.WATER, org.astratech.content.batteries.LeadAcidMaterials.FILL_WATER_MASS);

    private final MaterialIdentity identity;
    private final long first, second;

    MeteringProgram(MaterialIdentity identity, long first) { this(identity, first, 0); }
    MeteringProgram(MaterialIdentity identity, long first, long second) {
        this.identity = identity;
        this.first = first;
        this.second = second;
    }

    @Override public MeteringProgram step(boolean reverse) {
        MeteringProgram[] programs = values();
        return programs[Math.floorMod(ordinal() + (reverse ? -1 : 1), programs.length)];
    }

    private boolean boilerFuel() { return identity.equals(MaterialCatalog.CHARCOAL_MIX); }
    private boolean ceramicProgram() { return ordinal() >= WASH_WATER.ordinal(); }
    static MeteringProgram ceramicSample(ItemStack sample, ScaleSetting current, boolean reverse) {
        if (sample.isEmpty() || sample.getCount() != 1) return null;
        var matches = new ArrayList<MeteringProgram>();
        for (var program : values()) if (program.ceramicProgram()) {
            try { program.source(sample); matches.add(program); }
            catch (IllegalArgumentException | ArithmeticException invalid) { /* Keep the sample unchanged. */ }
        }
        if (matches.isEmpty()) return null;
        int selected = matches.indexOf(current);
        return matches.get(selected < 0 ? 0 : Math.floorMod(selected + (reverse ? -1 : 1), matches.size()));
    }
    @Override public Component label() {
        String masses = mass(first) + (second == 0 ? "" : " + " + mass(second));
        return Component.translatable("message.astratech.scale." + name().toLowerCase(Locale.ROOT), masses);
    }

    static String mass(long amount) {
        return org.astratech.material.MassDisplay.exactText(amount);
    }

    /** Measurement alone never grants permission to unpack a container or refine a profiled part. */
    static Component reading(ItemStack stack) {
        try {
            if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) throw new IllegalArgumentException();
            if (stack.getItem() instanceof MaterialCanisterItem) {
                long net = MaterialCanisterItem.contents(stack).orElseThrow().totalMicrograms();
                long gross = MaterialProfiles.require(stack).totalMicrograms();
                return Component.translatable("message.astratech.scale.canister", mass(net), mass(gross - net), mass(gross));
            }
            long total;
            if (ThermalWaterPackets.isPacket(stack)) total = ThermalWaterPackets.ledger(stack).totalMicrograms();
            else if (WaterBatchPackets.valid(stack)) total = WaterBatchPackets.require(stack).inputLedger().totalMicrograms();
            else if (ImpurityMaterials.isImpurity(stack.getItem()) || StandardMaterials.isStandardItem(stack.getItem())) {
                total = ElectrochemistryProcess.read(stack).totalMicrograms();
            } else {
                if (!!stack.hasTag()) throw new IllegalArgumentException();
                total = Math.multiplyExact(MaterialProfiles.require(stack).totalMicrograms(), stack.getCount());
            }
            if (total <= 0) throw new IllegalArgumentException();
            return Component.translatable("message.astratech.scale.weight", stack.getCount(), mass(total));
        } catch (RuntimeException invalid) {
            return Component.translatable("message.astratech.scale.unknown");
        }
    }

    @Override public MaterialLedger source(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() != 1 || MaterialStackData.hasCustomData(stack)
                || !(ImpurityMaterials.isImpurity(stack.getItem()) || stack.is(Items.CALCITE) || stack.is(Items.CHARCOAL))) {
            throw new IllegalArgumentException("Expected one plain material batch or a calibrated solid");
        }
        MaterialLedger ledger = MaterialStackPacking.readCanonicalStack(stack);
        if (ceramicProgram() && !ItemStack.matches(stack, ImpurityMaterials.create(ledger)))
            throw new IllegalArgumentException("Expected a canonical ceramic batch");
        if (ledger.amountsMicrograms().isEmpty() || ledger.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> !lot.identity().equals(identity)) || boilerFuel() && !SteamEngineProcess.acceptsFuel(stack)) {
            throw new IllegalArgumentException("Unexpected metering feed");
        }
        if (this == CARBON && !ledger.amountsMicrograms().keySet().stream().allMatch(lot -> lot.constituents().amountsMicrograms().isEmpty())) {
            throw new IllegalArgumentException("Expected pure carbon from reduction");
        }
        if (this == MOTHER) motherContents(ledger);
        return ledger;
    }

    // Store the original half-dose keys until a paid stroke joins their child ledgers.
    private MaterialLedger motherContents(MaterialLedger feed) {
        if (feed.totalMicrograms() > first) throw new IllegalArgumentException("Too much mother liquor");
        MaterialLedger actual = MaterialLedger.EMPTY;
        for (var entry : feed.amountsMicrograms().entrySet()) {
            var lot = entry.getKey();
            if (lot.basisMicrograms() != first / 2 || !SolarCrystallizationProcess.accepts(
                    ImpurityMaterials.create(MaterialLedger.of(lot, first / 2)))) {
                throw new IllegalArgumentException("Expected one 450 mg return of 26% brine");
            }
            actual = actual.plus(lot.constituents().times(entry.getValue() / lot.basisMicrograms()));
        }
        return actual;
    }

    @Override public List<ItemStack> returnFeed(ItemStack feed) {
        if (this != MOTHER || feed.isEmpty()) return List.of(feed);
        List<ItemStack> packets = new ArrayList<>(2);
        for (var entry : source(feed).amountsMicrograms().entrySet()) {
            for (long mass = entry.getValue(); mass > 0; mass -= first / 2) {
                packets.add(ImpurityMaterials.create(MaterialLedger.of(entry.getKey(), first / 2)));
            }
        }
        return packets;
    }

    record Cut(ItemStack remainder, ItemStack dose, ItemStack coolant) { }

    /** Accept more of the selected species only until the first full stroke is available. */
    @Override public ItemStack accumulate(ItemStack feed, ItemStack offered) {
        if (offered.isEmpty() || offered.getCount() > offered.getMaxStackSize()) return ItemStack.EMPTY;
        try {
            ItemStack unit = offered.copyWithCount(1);
            MaterialLedger added = source(unit);
            if (this == MOTHER && added.totalMicrograms() != first / 2) return ItemStack.EMPTY;
            if (!feed.isEmpty()) {
                MaterialLedger held = source(feed);
                if (held.totalMicrograms() >= first + second || boilerFuel()) return ItemStack.EMPTY;
                added = held.plus(added);
                unit = ImpurityMaterials.create(added);
            }
            return added.totalMicrograms() < first + second || prepare(unit) != null ? unit : ItemStack.EMPTY;
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return ItemStack.EMPTY;
        }
    }

    private boolean fits(MaterialLedger portion) {
        return switch (this) {
            // These are weighed bath salts. Their actual sampled elemental rounding stays in the lot.
            // Stoichiometric reaction stops still require their calibrated elemental vector below.
            case ALUMINIUM_CRYOLITE, ALUMINIUM_FLUORIDE -> portion.totalMicrograms() == first
                    && !portion.amountsMicrograms().isEmpty()
                    && portion.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
            case ABSORBER, SOLVENT, FLOW_TEST -> true;
            case CHARCOAL, CHARCOAL_32, CHARCOAL_40 -> SteamEngineProcess.acceptsFuel(ImpurityMaterials.create(portion));
            case STEAM -> SteamEngineProcess.validateCharge(portion, SteamEngineProcess.WORK_PER_CHARGE);
            default -> portion.elementalComposition().equals(ElectrochemistryMaterials.compoundLedger(identity, first).elementalComposition());
        };
    }

    // Split in whole formula increments so rounding from several small lots cannot accumulate in the dose.
    // A proportional split is still useful when separate sub-quantum tails complement one another.
    private MaterialLedger.Partition measure(MaterialLedger feed) {
        if (this == ALUMINIUM_CRYOLITE || this == ALUMINIUM_FLUORIDE) return feed.partition(first);
        if (feed.amountsMicrograms().size() > 1 && this != ABSORBER && this != SOLVENT && this != FLOW_TEST) {
            long quantum = MaterialDefinitions.formulaQuantumMicrograms(identity).orElseThrow();
            long needed = first;
            MaterialLedger dose = MaterialLedger.EMPTY;
            MaterialLedger tail = MaterialLedger.EMPTY;
            for (var entry : feed.amountsMicrograms().entrySet()) {
                long mass = entry.getValue();
                long take = Math.min(needed, mass - mass % quantum);
                var split = MaterialLedger.of(entry.getKey(), mass).partition(take);
                dose = dose.plus(split.portion());
                tail = tail.plus(split.remainder());
                needed -= take;
            }
            if (needed == 0 && fits(dose)) return new MaterialLedger.Partition(dose, tail);
        }
        return feed.partition(first);
    }

    @Override public Cut prepare(ItemStack stack) {
        if (stack.isEmpty()) return null;
        try {
            var source = source(stack);
            if (source.totalMicrograms() < first + second) return null;
            if (this == MOTHER) {
                var actual = motherContents(source);
                var dose = ImpurityMaterials.create(ElectrochemistryMaterials.solution(identity, actual));
                if (!validOutput(dose, 1) || !source.elementalComposition().equals(actual.elementalComposition())) return null;
                return new Cut(ItemStack.EMPTY, dose, ItemStack.EMPTY);
            }
            var a = measure(source);
            if (!fits(a.portion())) return null;
            var b = a.remainder().partition(second);
            if (!source.elementalComposition().equals(a.portion().elementalComposition()
                    .plus(b.portion().elementalComposition()).plus(b.remainder().elementalComposition()))) return null;
            ItemStack dose = ImpurityMaterials.create(a.portion());
            ItemStack tail = b.remainder().amountsMicrograms().isEmpty() ? ItemStack.EMPTY : ImpurityMaterials.create(b.remainder());
            if (!tail.isEmpty()) source(tail);
            return new Cut(tail, dose, second == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(b.portion()));
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return null;
        }
    }

    @Override public boolean validOutput(ItemStack stack, int slot) {
        long mass = slot == 1 ? first : second;
        if (mass <= 0 || !ImpurityMaterials.isImpurity(stack.getItem())) return false;
        if (this == MOTHER) return SolarCrystallizationProcess.accepts(stack)
                && ImpurityMaterials.requireContents(stack).totalMicrograms() == first;
        MaterialLedger actual = source(stack);
        return actual.totalMicrograms() == mass && (slot == 2 || fits(actual));
    }
}
