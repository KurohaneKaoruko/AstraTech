package org.astratech.content.electrochemistry.engineering;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.registry.ModContent;

/** Component forming, firing and flow checks with complete feed and process-water accounting. */
public final class EngineeringComponentProcess {
    public static final int FE_PER_TICK = 16;
    public static final int LINING_BATCH = 8;
    public enum Mode {
        CARBON_PRESS(80, 20), CARBON_BAKE(200, 900), CATHODE_FORM(40, 20),
        DIAPHRAGM_PRESS(80, 20), DIAPHRAGM_FIRE(200, 1200), DIAPHRAGM_FLOW(60, 20),
        GAS_PATH_PRESS(80, 20), GAS_PATH_FIRE(240, 1300), GAS_PATH_WATER(60, 20),
        VESSEL_PRESS(120, 20), VESSEL_FIRE(300, 1300), VESSEL_WATER(60, 20),
        COOLER_FORM(200, 1200), COOLER_WATER(60, 20), QUARTZ_GLASS(320, 2000), LINING_BLEND(100, 20), COPPER_CAST(160, 1150),
        LINING_FIRE(240, 1200), ALUMINIUM_CAST(200, 750), ALUMINIUM_DRAW(160, 20),
        LEAD_GRID_CAST(120, 350), BATTERY_GLASS_FUSE(320, 2000), SILICA_FIBER_DRAW(240, 2000),
        SILICA_SEPARATOR_FORM(120, 20), BATTERY_VESSEL_FORM(240, 2000), LEAD_PASTE_MIX(160, 40),
        LEAD_PLATE_PASTE(120, 20), LEAD_PLATE_CURE(600, 40), LEAD_PLATE_DRY(240, 60),
        LEAD_CELL_FILL(240, 20), LEAD_CELL_ASSEMBLE(160, 20);
        public final int ticks;
        /** Prescribed ideal program setpoint, not measured by a fictitious thermocouple. */
        public final int programCelsius;
        Mode(int ticks, int temperature) { this.ticks = ticks; this.programCelsius = temperature; }
        public Mode next() { return values()[(ordinal() + 1) % values().length]; }
    }
    private EngineeringComponentProcess() { }

    public static boolean isProduct(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize()) return false;
        try {
            if (org.astratech.content.batteries.LeadAcidManufacturing.isProduct(stack)) return true;
            if (wetCeramic(stack)) return retainedWater(stack.copyWithCount(1)) != null;
            if (stack.is(org.astratech.content.aluminium.AluminiumContent.WIRE_ROD.get())
                    || stack.is(org.astratech.content.aluminium.AluminiumContent.WIRE.get())) return !stack.hasTag();
            MaterialLedger ledger = read(stack.copyWithCount(1));
            if (ImpurityMaterials.contents(stack).isPresent()) {
                return !ledger.amountsMicrograms().isEmpty() && (pureWater(ledger) || QuartzGlassProcess.quartz(ledger)
                        || MineralLiningProcess.alumina(ledger)
                        || RecoveredCopperCastingProcess.copper(ledger)
                        || ledger.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(MaterialDefinitions.pureElement("aluminium")))
                        || ledger.equals(EngineeringComponentMaterials.charcoal(ledger.totalMicrograms())));
            }
            for (var item : List.of(EngineeringComponentContent.GREEN_CARBON, EngineeringComponentContent.BAKED_CARBON_ANODE,
                    EngineeringComponentContent.IRON_CATHODE, EngineeringComponentContent.GREEN_DIAPHRAGM,
                    EngineeringComponentContent.GREEN_GAS_PATH, EngineeringComponentContent.GREEN_VESSEL,
                    EngineeringComponentContent.FIRED_DIAPHRAGM, EngineeringComponentContent.FIRED_GAS_PATH,
                    EngineeringComponentContent.FIRED_VESSEL, EngineeringComponentContent.CERAMIC_DIAPHRAGM,
                    EngineeringComponentContent.CERAMIC_GAS_PATH, EngineeringComponentContent.CERAMIC_VESSEL,
                    EngineeringComponentContent.GLASS_BLANK, EngineeringComponentContent.FORMED_COOLER,
                    EngineeringComponentContent.GLASS_COOLER)) {
                if (ordinary(stack, item.get().getDefaultInstance())) return true;
            }
            if (ordinary(stack, new ItemStack(ModContent.LINING_MIX.get()))
                    || ordinary(stack, new ItemStack(ModContent.FIRED_LINING.get()))) return true;
            if (ordinary(stack, new ItemStack(Items.COPPER_INGOT))) return true;
            return false;
        } catch (RuntimeException invalid) { return false; }
    }

    public static boolean accepts(Mode mode, int slot, ItemStack stack) {
        if (org.astratech.content.batteries.LeadAcidManufacturing.handles(mode))
            return org.astratech.content.batteries.LeadAcidManufacturing.accepts(mode, slot, stack);
        if (mode == Mode.ALUMINIUM_CAST) return slot == 0 && org.astratech.content.aluminium.AluminiumWireProcess.cast(stack) != null;
        if (mode == Mode.ALUMINIUM_DRAW) return slot == 0 && org.astratech.content.aluminium.AluminiumWireProcess.draw(stack) != null;
        if (mode != Mode.LINING_FIRE) return accepts(slot, stack);
        return slot == 0 && stack != null && stack.is(ModContent.LINING_MIX.get()) && accepts(slot, stack);
    }

    public static boolean accepts(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize()) return false;
        try {
            if (slot == 1) return ordinary(stack, EngineeringComponentContent.SUGAR_BINDER.get().getDefaultInstance())
                    || MineralLiningProcess.acceptsAlumina(stack);
            if (slot == 2) return pureWater(read(stack.copyWithCount(1)));
            if (slot != 0) return false;
            ItemStack unit = stack.copyWithCount(1);
            if (wetCeramic(unit)) return retainedWater(unit) != null;
            if (MineralLiningProcess.acceptsQuartz(unit)) return true;
            if (RecoveredCopperCastingProcess.prepare(stack) != null) return true;
            if (QuartzGlassProcess.prepare(unit) != null) return true;
            if (stack.is(Items.CHARCOAL)) return !stack.hasTag() && read(unit).equals(EngineeringComponentMaterials.charcoal(408_000_000_000L));
            if (stack.is(ModContent.LINING_MIX.get())) return !stack.hasTag()
                    && read(unit).equals(EngineeringComponentMaterials.lining(1));
            if (stack.is(EngineeringItems.IRON_PLATE.get())) return structural(unit, EngineeringComponentMaterials.IRON_CATHODE);
            for (var item : List.of(EngineeringComponentContent.GREEN_CARBON, EngineeringComponentContent.GREEN_DIAPHRAGM,
                    EngineeringComponentContent.GREEN_GAS_PATH, EngineeringComponentContent.GREEN_VESSEL,
                    EngineeringComponentContent.FIRED_DIAPHRAGM, EngineeringComponentContent.FIRED_GAS_PATH,
                    EngineeringComponentContent.FIRED_VESSEL, EngineeringComponentContent.GLASS_BLANK,
                    EngineeringComponentContent.FORMED_COOLER)) if (ordinary(unit, item.get().getDefaultInstance())) return true;
            MaterialLedger ledger = read(unit);
            return ledger.equals(EngineeringComponentMaterials.charcoal(ledger.totalMicrograms()))
                    && ledger.totalMicrograms() >= 2_040_000_000L;
        } catch (RuntimeException invalid) { return false; }
    }

    public static Plan prepare(Mode mode, ItemStack feed, ItemStack binder, ItemStack water, RegistryAccess registries) {
        if (org.astratech.content.batteries.LeadAcidManufacturing.handles(mode))
            return org.astratech.content.batteries.LeadAcidManufacturing.prepare(mode, feed, binder, water);
        if (mode == null || !accepts(mode, 0, feed) || !binder.isEmpty() && !accepts(mode, 1, binder)
                || !water.isEmpty() && !accepts(mode, 2, water)) return null;
        List<Use> uses = new ArrayList<>();
        List<ItemStack> products = new ArrayList<>();
        MaterialProcessAudit.Rule rule = MaterialProcessAudit.Rule.IDENTITY_PRESERVING;
        switch (mode) {
            case ALUMINIUM_CAST, ALUMINIUM_DRAW -> {
                if (!binder.isEmpty() || !water.isEmpty()) return null;
                var charge = mode == Mode.ALUMINIUM_CAST ? org.astratech.content.aluminium.AluminiumWireProcess.cast(feed)
                        : org.astratech.content.aluminium.AluminiumWireProcess.draw(feed);
                if (charge == null) return null;
                uses.add(new Use(0, 1, charge.source()));
                products.addAll(charge.products());
            }
            case CARBON_PRESS -> {
                MaterialLedger source = read(feed.copyWithCount(1));
                long taken = 2_040_000_000L;
                if (!source.equals(EngineeringComponentMaterials.charcoal(source.totalMicrograms())) || source.totalMicrograms() < taken
                        || !ordinary(binder, EngineeringComponentContent.SUGAR_BINDER.get().getDefaultInstance())) return null;
                uses.add(new Use(0, 1, source));
                uses.add(new Use(1, 1, read(binder.copyWithCount(1))));
                addPacket(products, source.partition(taken).remainder());
                products.add(new ItemStack(EngineeringComponentContent.GREEN_CARBON.get()));
                if (takeWater(water, 18_000_000L, uses, products) == null) return null;
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case CARBON_BAKE -> {
                if (!ordinary(feed, EngineeringComponentContent.GREEN_CARBON.get().getDefaultInstance())) return null;
                uses.add(new Use(0, 1, read(feed.copyWithCount(1))));
                products.add(new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get()));
                products.add(ImpurityMaterials.create(EngineeringComponentMaterials.water(216_000_000L)));
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case CATHODE_FORM -> {
                if (!feed.is(EngineeringItems.IRON_PLATE.get()) || !structural(feed.copyWithCount(1), EngineeringComponentMaterials.IRON_CATHODE)) return null;
                uses.add(new Use(0, 1, EngineeringComponentMaterials.ledger(MaterialDefinitions.pureElement("iron"), EngineeringComponentMaterials.IRON_CATHODE.totalMicrograms())));
                products.add(new ItemStack(EngineeringComponentContent.IRON_CATHODE.get()));
            }
            case DIAPHRAGM_PRESS, GAS_PATH_PRESS, VESSEL_PRESS -> {
                int count = mode == Mode.VESSEL_PRESS ? 4 : 1;
                if (!feed.is(ModContent.LINING_MIX.get()) || !!feed.hasTag() || feed.getCount() < count
                        || !read(feed.copyWithCount(1)).equals(EngineeringComponentMaterials.lining(1))) return null;
                uses.add(new Use(0, count, EngineeringComponentMaterials.lining(count)));
                ItemStack green = new ItemStack(mode == Mode.VESSEL_PRESS ? EngineeringComponentContent.GREEN_VESSEL.get()
                        : mode == Mode.GAS_PATH_PRESS ? EngineeringComponentContent.GREEN_GAS_PATH.get() : EngineeringComponentContent.GREEN_DIAPHRAGM.get());
                products.add(green);
                long mass = 18_000_000_000L * count;
                MaterialLedger retained = takeWater(water, mass, uses, products);
                if (retained == null) return null;
                if (!retained.equals(EngineeringComponentMaterials.water(mass)))
                    MaterialStackData.setCustomData(green, envelope(retained));
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case DIAPHRAGM_FIRE, GAS_PATH_FIRE, VESSEL_FIRE -> {
                var green = mode == Mode.VESSEL_FIRE ? EngineeringComponentContent.GREEN_VESSEL
                        : mode == Mode.GAS_PATH_FIRE ? EngineeringComponentContent.GREEN_GAS_PATH : EngineeringComponentContent.GREEN_DIAPHRAGM;
                var fired = mode == Mode.VESSEL_FIRE ? EngineeringComponentContent.FIRED_VESSEL
                        : mode == Mode.GAS_PATH_FIRE ? EngineeringComponentContent.FIRED_GAS_PATH : EngineeringComponentContent.FIRED_DIAPHRAGM;
                if (!feed.is(green.get())) return null;
                MaterialLedger retained = retainedWater(feed.copyWithCount(1));
                uses.add(new Use(0, 1, read(feed.copyWithCount(1))));
                products.add(new ItemStack(fired.get()));
                products.add(ImpurityMaterials.create(retained));
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case DIAPHRAGM_FLOW, GAS_PATH_WATER, VESSEL_WATER, COOLER_WATER -> {
                var before = mode == Mode.DIAPHRAGM_FLOW ? EngineeringComponentContent.FIRED_DIAPHRAGM
                        : mode == Mode.GAS_PATH_WATER ? EngineeringComponentContent.FIRED_GAS_PATH
                        : mode == Mode.VESSEL_WATER ? EngineeringComponentContent.FIRED_VESSEL : EngineeringComponentContent.FORMED_COOLER;
                var after = mode == Mode.DIAPHRAGM_FLOW ? EngineeringComponentContent.CERAMIC_DIAPHRAGM
                        : mode == Mode.GAS_PATH_WATER ? EngineeringComponentContent.CERAMIC_GAS_PATH
                        : mode == Mode.VESSEL_WATER ? EngineeringComponentContent.CERAMIC_VESSEL : EngineeringComponentContent.GLASS_COOLER;
                if (!ordinary(feed, before.get().getDefaultInstance())) return null;
                uses.add(new Use(0, 1, read(feed.copyWithCount(1))));
                products.add(new ItemStack(after.get()));
                // A flow check returns the same water, including every sampled lot and any excess.
                if (water.isEmpty() || water.getCount() != 1) return null;
                MaterialLedger inspected = read(water);
                if (!pureWater(inspected) || inspected.totalMicrograms() < 1_000_000_000L) return null;
                uses.add(new Use(2, 1, inspected));
                products.add(water.copy());
            }
            case COOLER_FORM -> {
                if (!ordinary(feed, EngineeringComponentContent.GLASS_BLANK.get().getDefaultInstance())) return null;
                uses.add(new Use(0, 1, read(feed.copyWithCount(1))));
                products.add(new ItemStack(EngineeringComponentContent.FORMED_COOLER.get()));
            }
            case QUARTZ_GLASS -> {
                QuartzGlassProcess.Charge charge = QuartzGlassProcess.prepare(feed);
                if (charge == null || !binder.isEmpty() || !water.isEmpty()) return null;
                uses.add(new Use(0, 1, charge.source()));
                products.add(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()));
                addPacket(products, charge.remainder());
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case LINING_BLEND -> {
                var charge = MineralLiningProcess.prepare(feed, binder);
                if (charge == null || !water.isEmpty()) return null;
                uses.add(new Use(0, 1, charge.quartz().source()));
                uses.add(new Use(1, 1, charge.alumina().source()));
                products.add(new ItemStack(ModContent.LINING_MIX.get()));
                addPacket(products, charge.quartz().remainder());
                addPacket(products, charge.alumina().remainder());
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case LINING_FIRE -> {
                if (!feed.is(ModContent.LINING_MIX.get()) || feed.getCount() < LINING_BATCH
                        || !binder.isEmpty() || !water.isEmpty()) return null;
                // Pin only the eight reserved bricks. A hopper may add identical bricks to the queue
                // while the transaction still checks the entire live stack before removing this batch.
                feed = feed.copyWithCount(LINING_BATCH);
                uses.add(new Use(0, LINING_BATCH, read(feed)));
                products.add(new ItemStack(ModContent.FIRED_LINING.get(), LINING_BATCH));
                rule = MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
            }
            case COPPER_CAST -> {
                var charge = RecoveredCopperCastingProcess.prepare(feed);
                if (charge == null || !binder.isEmpty() || !water.isEmpty()) return null;
                uses.add(new Use(0, 1, charge.source()));
                products.add(new ItemStack(Items.COPPER_INGOT));
                addPacket(products, charge.remainder());
            }
        }
        MaterialLedger input = MaterialLedger.EMPTY;
        for (Use use : uses) input = input.plus(use.ledger());
        MaterialProcessDefinition definition = new MaterialProcessDefinition(EngineeringComponentMaterials.id("component_" + mode.name().toLowerCase(java.util.Locale.ROOT)),
                input, products.stream().map(EngineeringComponentProcess::read).toList(), rule, mode.ticks);
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Mode", mode.name());
        snapshot.putInt("ProgramCelsius", mode.programCelsius);
        for (Use use : uses) {
            ItemStack stack = use.slot() == 0 ? feed : use.slot() == 1 ? binder : water;
            snapshot.put("Input" + use.slot(), stack.save(new net.minecraft.nbt.CompoundTag()));
        }
        return new Plan(definition, List.copyOf(uses), List.copyOf(products), snapshot);
    }

    private static MaterialLedger takeWater(ItemStack stack, long amount, List<Use> uses, List<ItemStack> products) {
        if (stack.isEmpty() || stack.getCount() != 1) return null;
        MaterialLedger source;
        try { source = read(stack); } catch (RuntimeException invalid) { return null; }
        if (!pureWater(source) || source.totalMicrograms() < amount) return null;
        MaterialLedger.Partition split = source.partition(amount);
        if (!split.portion().elementalComposition().equals(EngineeringComponentMaterials.water(amount).elementalComposition())) return null;
        uses.add(new Use(2, 1, source));
        // Preserve the actual source split; rebuilding a default remainder would discard sampled rounding tails.
        addPacket(products, split.remainder());
        return split.portion();
    }

    private static boolean wetCeramic(ItemStack stack) {
        return stack.is(EngineeringComponentContent.GREEN_GAS_PATH.get()) || stack.is(EngineeringComponentContent.GREEN_DIAPHRAGM.get())
                || stack.is(EngineeringComponentContent.GREEN_VESSEL.get());
    }

    private static CompoundTag envelope(MaterialLedger water) {
        CompoundTag data = new CompoundTag();
        data.put("FormingWaterV1", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, water).result().orElseThrow());
        return data;
    }

    /** Earlier plain compacts always carried exactly the fixed recipe's water. */
    private static MaterialLedger retainedWater(ItemStack unit) {
        long mass = unit.is(EngineeringComponentContent.GREEN_VESSEL.get()) ? 72_000_000_000L : 18_000_000_000L;
        MaterialLedger reference = EngineeringComponentMaterials.water(mass);
        if (!unit.hasTag()) return reference;
        CompoundTag data = MaterialStackData.customData(unit);
        if (data == null || unit.getTag().getAllKeys().size() != 1)
            throw new IllegalArgumentException("Unknown wet compact");
        MaterialLedger water = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, data.get("FormingWaterV1")).result().orElseThrow();
        if (!pureWater(water) || !water.elementalComposition().equals(reference.elementalComposition()) || !envelope(water).equals(data)) {
            throw new IllegalArgumentException("Wrong forming-water payload");
        }
        return water;
    }
    private static boolean pureWater(MaterialLedger ledger) {
        return !ledger.amountsMicrograms().isEmpty() && ledger.amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(MaterialCatalog.WATER));
    }
    private static void addPacket(List<ItemStack> products, MaterialLedger ledger) {
        if (!ledger.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(ledger));
    }
    private static boolean structural(ItemStack stack, MaterialComposition composition) {
        return !stack.isEmpty() && !stack.hasTag() && MaterialProfiles.find(stack).filter(composition::equals).isPresent();
    }
    private static boolean ordinary(ItemStack stack, ItemStack reference) {
        return stack != null && !stack.isEmpty() && stack.is(reference.getItem()) && !stack.hasTag()
                && read(stack.copyWithCount(1)).equals(read(reference));
    }
    public static MaterialLedger read(ItemStack stack) {
        if (!wetCeramic(stack) || !stack.hasTag()) return MaterialStackPacking.readCanonicalStack(stack);
        int units = stack.is(EngineeringComponentContent.GREEN_VESSEL.get()) ? 4 : 1;
        MaterialLedger contents = EngineeringComponentMaterials.lining(units).plus(retainedWater(stack.copyWithCount(1)));
        MaterialLot green = MaterialLot.mixture(EngineeringComponentMaterials.GREEN_CERAMIC, contents);
        return MaterialLedger.of(green, contents.totalMicrograms()).times(stack.getCount());
    }
    public record Use(int slot, int count, MaterialLedger ledger) { }
    public record Plan(MaterialProcessDefinition definition, List<Use> uses, List<ItemStack> products, CompoundTag snapshot) {
        public Plan { uses = List.copyOf(uses); products = products.stream().map(ItemStack::copy).toList(); snapshot = snapshot.copy(); }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
    }
}
