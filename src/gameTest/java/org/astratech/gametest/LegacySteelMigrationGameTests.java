package org.astratech.gametest;

import static org.astratech.gametest.SteelCampaignGameTests.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.steel.SteelRetortBlockEntity;

/** Frozen receipts captured from the shipped Alpha.30 jar, independent of migration code. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LegacySteelMigrationGameTests {
    private static CompoundTag fixture(GameTestHelper h,int mode) {
        String file="/data/astratech/fixtures/alpha30/steel/legacy-"+mode+".snbt";
        try(var in=LegacySteelMigrationGameTests.class.getResourceAsStream(file)) {
            if(in==null)throw new IllegalStateException("Missing frozen receipt "+file);
            var tag=TagParser.parseTag(new String(in.readAllBytes(),StandardCharsets.UTF_8));
            tag.getCompound(KEY).putLong("LastProcessTick",h.getLevel().getGameTime());return tag;
        } catch(Exception e){throw new IllegalStateException(e);}
    }
    private static void loadReceipt(GameTestHelper h,SteelRetortBlockEntity r,CompoundTag receipt) {
        r.loadCustomOnly(receipt.copy(),h.getLevel().registryAccess());
    }
    @GameTest(template="empty",batch="legacy_steel")
    public static void realAlpha30ReceiptsKeepAllInputsHeatAndPaidProgress(GameTestHelper h) {
        var r=build(h);
        for(int mode=0;mode<3;mode++) {
            var receipt=fixture(h,mode);var before=receipt.copy();var old=receipt.getCompound(KEY);
            loadReceipt(h,r,receipt);var saved=state(r);var inv=old.getCompound("Inventory").copy();inv.putInt("Size",14);
            h.assertTrue(!r.quarantined()&&r.progress()==1&&r.campaignMode()==(mode==0)
                    &&saved.getInt("Energy")==old.getInt("Energy")&&saved.getCompound("Inventory").equals(inv)
                    &&saved.getCompound("Batch").getInt("Duration")== (mode==0?1800:400)
                    &&receipt.equals(before),"Old receipt keeps exact inventory, energy and one paid step, mode "+mode);
            var next=saved.copy();loadReceipt(h,r,r.saveWithFullMetadata());
            h.assertTrue(!r.quarantined()&&next.equals(state(r)),"Migrated state is idempotent");
            r.processTick();r.processTick();h.assertTrue(next.equals(state(r)),"Reload cannot buy another step in the captured world tick");
        }
        System.out.println("LEGACY_STEEL_MIGRATION_PASS real_fixtures=3 paid_progress=1 inventories=8_to_14 idempotent=true");h.succeed();
    }
    @GameTest(template="empty",batch="legacy_steel")
    public static void alteredLegacyContractsAndPaymentsStayQuarantined(GameTestHelper h) {
        var r=build(h);
        for(int edit=0;edit<4;edit++) {
            var tag=fixture(h,0);var s=tag.getCompound(KEY);var b=s.getCompound("Batch");
            switch(edit) {
                case 0 -> b.getCompound("Definition").putString("Output0","forged");
                case 1 -> b.getCompound("InputSnapshot").getCompound("Reduction").putString("Feed","forged");
                case 2 -> s.putInt("CampaignPaidFE",128);
                case 3 -> b.putInt("Duration",1599);
            }
            var expected=s.copy();loadReceipt(h,r,tag);r.processTick();
            h.assertTrue(r.quarantined()&&r.progress()==0&&state(r).equals(expected),"Preserve rejected original receipt "+edit);
        }
        h.succeed();
    }
    @GameTest(template="empty",batch="legacy_steel",timeoutTicks=240)
    public static void completedOldCampaignStillPaysForEveryAddedHeatStep(GameTestHelper h) {
        var r=build(h);var tag=fixture(h,0);var s=tag.getCompound(KEY);s.getCompound("Batch").putInt("Progress",1600);
        s.putInt("CampaignPaidFE",102400);loadReceipt(h,r,tag);
        h.assertTrue(!r.quarantined()&&r.progress()==1600,"Accept the previously completed 1600-step boundary");
        // The original receipt retains 448 FE. Another 12,352 FE must enter the live port.
        supply(h,power(r),12352);
        h.runAfterDelay(199,()->h.assertTrue(r.progress()==1799&&port(r).getStackInSlot(0).getCount()==7,"No early output from legacy paid work"));
        h.runAfterDelay(200,()->h.assertTrue(r.progress()==1800&&power(r).getEnergyStored()==0&&port(r).getStackInSlot(0).getCount()==7,"Exactly 200 additional paid steps before commit"));
        h.runAfterDelay(201,()->{expectProducts(h,r,1);h.assertTrue(r.progress()==0&&port(r).getStackInSlot(0).isEmpty(),"Commit only after all added heat is paid");h.succeed();});
    }
}
