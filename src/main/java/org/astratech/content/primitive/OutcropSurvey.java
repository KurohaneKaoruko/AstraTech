package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.astratech.content.geology.GeologyOreSourceBatch.WorldgenSource;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralImports;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.tinbeneficiation.CassiteritePlacer;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.material.MaterialProfiles;

/** Inspect a five-by-five patch of the exposed face under the hammer. No sample, loot or terrain edits. */
final class OutcropSurvey {
    static final String PREFIX = "message.astratech.outcrop.";
    private static final int RADIUS = 2;
    private static final int DELAY = 12;
    private static final WorldgenSource IRON = SteelMaterials.source().worldgenSource().orElseThrow();
    private static final WorldgenSource TIN = TinBeneficiationMaterials.source().worldgenSource().orElseThrow();
    private static final WorldgenSource RIVER = CassiteritePlacer.source().worldgenSource().orElseThrow();
    private static final MineralDeposits.Deposit COPPER = rock("native_copper"), CUPRITE = rock("cuprite");
    private static final List<Ore> ORES = ores();

    private record Ore(Block block, int charge) { }
    record Face(BlockPos pos, BlockState state, Vec3 point, int distance) { }

    private OutcropSurvey() { }

    private static MineralDeposits.Deposit rock(String key) {
        return MineralDeposits.deposits().stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
    }

    private static Ore copper(MineralDeposits.Deposit rock) {
        return new Ore(((BlockItem) rock.stack().getItem()).getBlock(), HearthCopper.count(rock));
    }

    private static List<Ore> ores() {
        return List.of(copper(COPPER), copper(CUPRITE), new Ore(TinBeneficiationContent.CASSITERITE_ORE.get(), 1),
                new Ore(TinBeneficiationContent.CASSITERITE_GRAVEL.get(), CassiteritePlacer.BLOCKS),
                new Ore(SteelContent.HEMATITE_ORE.get(), 1));
    }

    private static Ore ore(BlockState state) {
        for (var ore : ORES) if (state.is(ore.block())) return ore;
        return null;
    }

    private static boolean inspectable(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.GRANITE) || state.is(Blocks.DEEPSLATE)
                || state.is(Blocks.ANDESITE) || state.is(Blocks.TERRACOTTA) || state.is(Blocks.SANDSTONE)
                || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.GRAVEL) || ore(state) != null;
    }

    static InteractionResult use(UseOnContext context, MiningHammerItem tool) {
        var player = context.getPlayer();
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var side = context.getClickedFace();
        if (player == null || player.level() != level || !player.isAlive() || !PrimitiveStartConfig.appliesTo(player)
                || context.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown()
                || !player.getOffhandItem().isEmpty() || !player.getMainHandItem().is(tool)
                || context.getItemInHand() != player.getMainHandItem() || player.getCooldowns().isOnCooldown(tool)
                || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !inspectable(level.getBlockState(pos)) || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, side, context.getItemInHand())) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel world) || !(player instanceof ServerPlayer observer)) return InteractionResult.PASS;
        Vec3 eye = player.getEyePosition();
        Vec3 click = context.getClickLocation();
        Vec3 centre = Vec3.atCenterOf(pos);
        Vec3 normal = Vec3.atLowerCornerOf(side.getNormal());
        Vec3 delta = click.subtract(centre);
        if (!Double.isFinite(click.lengthSqr()) || eye.distanceToSqr(click) > 36.0
                || Math.abs(delta.dot(normal) - .5) > .001 || Math.abs(delta.x) > .501
                || Math.abs(delta.y) > .501 || Math.abs(delta.z) > .501) return InteractionResult.PASS;
        // Clip only through loaded terrain. The first hit must be the exact face, including at the edges.
        if (!loaded(world, eye, pos) || !visible(world, observer, eye, click, pos, side)) return InteractionResult.PASS;
        Direction across = side.getAxis().isVertical() ? Direction.EAST : side.getClockWise();
        Direction up = side.getAxis().isVertical() ? Direction.SOUTH : Direction.UP;
        var faces = new ArrayList<Face>();
        faces.add(new Face(pos, world.getBlockState(pos), click, 0));
        for (int u = -RADIUS; u <= RADIUS; u++) for (int v = -RADIUS; v <= RADIUS; v++) {
            if (u == 0 && v == 0) continue;
            var at = pos.relative(across, u).relative(up, v);
            if (world.isOutsideBuildHeight(at) || !world.getWorldBorder().isWithinBounds(at)
                    || !loaded(world, eye, at) || !world.mayInteract(player, at)) continue;
            var state = world.getBlockState(at);
            if (!inspectable(state)) continue;
            var point = Vec3.atCenterOf(at).add(normal.scale(.5));
            if (visible(world, observer, eye, point, at, side)) faces.add(new Face(at, state, point, u * u + v * v));
        }
        // Switching tools in the same tick cannot repeat the survey. Keep any pre-existing cooldowns.
        for (var hammer : List.of(PrimitiveStartContent.STONE_HAMMER.get(), PrimitiveStartContent.COPPER_HAMMER.get(),
                PrimitiveStartContent.BRONZE_PICK.get())) {
            if (!player.getCooldowns().isOnCooldown(hammer)) player.getCooldowns().addCooldown(hammer, DELAY);
        }
        var focus = faces.stream().filter(f -> ore(f.state()) != null).min(Comparator.comparingInt(Face::distance));
        if (focus.isPresent()) {
            var match = ore(focus.get().state());
            int exposed = 0;
            for (var face : faces) if (face.state().is(match.block())) {
                exposed++;
                var at = face.point().add(normal.scale(.04));
                world.sendParticles(observer, new BlockParticleOption(ParticleTypes.BLOCK, face.state()), false,
                        at.x, at.y, at.z, 5, .09, .09, .09, .018);
            }
            player.displayClientMessage(Component.translatable(PREFIX + "found", match.block().getName(), exposed,
                    carried(observer, match.block()), match.charge()), true);
        } else {
            player.displayClientMessage(guide(world, observer, faces), true);
        }
        return InteractionResult.CONSUME;
    }

    private static boolean loaded(ServerLevel world, Vec3 eye, BlockPos target) {
        var start = BlockPos.containing(eye);
        // A biome sample can select a neighbouring four-block cell, even at the edge of a chunk.
        int margin = 4;
        return world.hasChunksAt(new BlockPos(Math.min(start.getX(), target.getX()) - margin, target.getY(),
                Math.min(start.getZ(), target.getZ()) - margin), new BlockPos(Math.max(start.getX(), target.getX()) + margin,
                target.getY(), Math.max(start.getZ(), target.getZ()) + margin));
    }

    private static boolean visible(ServerLevel world, ServerPlayer observer, Vec3 eye, Vec3 point,
                                   BlockPos pos, Direction side) {
        var inside = point.lerp(Vec3.atCenterOf(pos), .002);
        var hit = world.clip(new ClipContext(eye, inside, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, observer));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) && hit.getDirection() == side;
    }

    private static int carried(ServerPlayer player, Block block) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(block.asItem()) && stack.getCount() <= stack.getMaxStackSize()
                    && !MineralImports.ambiguousItems().contains(stack.getItem()) && MaterialProfiles.isUnmodifiedFeed(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static boolean suited(Holder<Biome> biome, int y, WorldgenSource source) {
        return y >= source.minimumY() && y <= source.maximumY()
                && biome.is(TagKey.create(Registries.BIOME, source.biomeTagId()));
    }

    // The two rocks must actually touch along a visible edge. A contact is a search lead, never an ore reading.
    static BlockPos contact(List<Face> faces, WorldgenSource source, Function<BlockPos, Holder<Biome>> biomeAt) {
        var host = BlockTags.create(source.hostTagId());
        var other = BlockTags.create(source.contactTagId());
        Face closest = null;
        for (var face : faces) {
            if (closest != null && closest.distance() <= face.distance()) continue;
            if (!face.state().is(host) || !suited(biomeAt.apply(face.pos()), face.pos().getY(), source)) continue;
            for (var adjacent : faces) if (face.pos().distManhattan(adjacent.pos()) == 1
                    && adjacent.state().is(other)) {
                closest = face;
                break;
            }
        }
        return closest == null ? null : closest.pos();
    }

    private static Component guide(ServerLevel world, ServerPlayer observer, List<Face> faces) {
        if (!world.dimension().equals(Level.OVERWORLD)) return Component.translatable(PREFIX + "overworld");
        var centre = faces.get(0);
        int y = centre.pos().getY();
        var biome = world.getBiome(centre.pos());
        if (centre.state().is(Blocks.GRAVEL)) {
            boolean bed = suited(biome, y, RIVER) && world.getBlockState(centre.pos().above()).is(Blocks.WATER)
                    && world.getFluidState(centre.pos().above()).isSource();
            return Component.translatable(PREFIX + (bed ? "river" : "gravel"), CassiteritePlacer.BLOCKS);
        }
        var iron = contact(faces, IRON, world::getBiome);
        var tin = contact(faces, TIN, world::getBiome);
        boolean bronze = observer.getMainHandItem().is(PrimitiveStartContent.BRONZE_PICK.get());
        if (iron != null && (tin == null || bronze)) return Component.translatable(PREFIX + "iron", iron.getY());
        if (tin != null) return Component.translatable(PREFIX + "tin", tin.getY());
        if (bronze) return Component.translatable(PREFIX + (suited(biome, y, IRON) ? "iron_host" : "iron_zone"),
                IRON.minimumY(), IRON.maximumY());
        if (observer.getMainHandItem().is(PrimitiveStartContent.COPPER_HAMMER.get())) {
            return Component.translatable(PREFIX + (suited(biome, y, TIN) ? "tin_host" : "tin_zone"),
                    TIN.minimumY(), TIN.maximumY());
        }
        boolean deep = centre.state().is(Blocks.DEEPSLATE) || centre.state().is(Blocks.ANDESITE)
                || centre.state().is(Blocks.STONE) && y < CUPRITE.minY();
        var deposit = deep ? COPPER : CUPRITE;
        return Component.translatable(PREFIX + (deep ? "native" : "cuprite"), deposit.minY(), deposit.maxY());
    }
}
