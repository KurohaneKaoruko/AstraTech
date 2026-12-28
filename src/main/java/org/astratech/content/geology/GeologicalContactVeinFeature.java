package org.astratech.content.geology;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

/** Places a thin, irregular ribbon along the interface between declared geological host tags. */
public final class GeologicalContactVeinFeature extends Feature<ContactVeinConfiguration> {
    public GeologicalContactVeinFeature() {
        super(ContactVeinConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<ContactVeinConfiguration> context) {
        ContactVeinConfiguration config = context.config();
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        var hostTag = config.hostTagKey();
        var contactTag = config.contactTagKey();

        List<Contact> contacts = findContacts(level, origin, config, hostTag, contactTag);
        if (contacts.isEmpty()) {
            return false;
        }

        Contact contact = contacts.get(random.nextInt(contacts.size()));
        Direction[] tangentAxes = tangents(contact.normal());
        Direction along = random.nextBoolean() ? tangentAxes[0] : tangentAxes[0].getOpposite();
        Direction across = random.nextBoolean() ? tangentAxes[1] : tangentAxes[1].getOpposite();
        Set<BlockPos> replacements = new HashSet<>();
        int lateralDrift = 0;
        int longitudinalDrift = 0;
        int firstStep = -(config.length() / 2);

        for (int step = 0; step < config.length(); step++) {
            if (config.drift() > 0 && random.nextInt(3) == 0) {
                lateralDrift = drift(lateralDrift, config.drift(), random);
                longitudinalDrift = drift(longitudinalDrift, config.drift(), random);
            }
            BlockPos center = contact.position()
                    .relative(along, firstStep + step + longitudinalDrift)
                    .relative(across, lateralDrift);
            for (int width = -config.thickness(); width <= config.thickness(); width++) {
                BlockPos candidate = center.relative(across, width);
                if (isContactHost(level, candidate, hostTag, contactTag)) {
                    replacements.add(candidate.immutable());
                }
            }
        }

        int placed = 0;
        for (BlockPos position : replacements) {
            if (isContactHost(level, position, hostTag, contactTag)
                    && level.setBlock(position, config.oreState(), 2)) {
                placed++;
            }
        }
        return placed > 0;
    }

    private static List<Contact> findContacts(WorldGenLevel level, BlockPos origin,
                                              ContactVeinConfiguration config,
                                              net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> hostTag,
                                              net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> contactTag) {
        List<Contact> contacts = new ArrayList<>();
        int minY = Math.max(level.getMinBuildHeight(), origin.getY() + config.minYOffset());
        int maxY = Math.min(level.getMaxBuildHeight() - 1, origin.getY() + config.maxYOffset());
        int radius = config.searchRadius();

        for (int y = minY; y <= maxY; y++) {
            for (int x = origin.getX() - radius; x <= origin.getX() + radius; x++) {
                for (int z = origin.getZ() - radius; z <= origin.getZ() + radius; z++) {
                    BlockPos position = new BlockPos(x, y, z);
                    if (!level.getBlockState(position).is(hostTag)) {
                        continue;
                    }
                    for (Direction direction : Direction.values()) {
                        if (level.getBlockState(position.relative(direction)).is(contactTag)) {
                            contacts.add(new Contact(position, direction));
                        }
                    }
                }
            }
        }
        return contacts;
    }

    private static boolean isContactHost(WorldGenLevel level, BlockPos position,
                                        net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> hostTag,
                                        net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> contactTag) {
        if (!level.getBlockState(position).is(hostTag)) {
            return false;
        }
        for (Direction direction : Direction.values()) {
            if (level.getBlockState(position.relative(direction)).is(contactTag)) {
                return true;
            }
        }
        return false;
    }

    private static Direction[] tangents(Direction normal) {
        return switch (normal.getAxis()) {
            case X -> new Direction[] {Direction.UP, Direction.SOUTH};
            case Y -> new Direction[] {Direction.EAST, Direction.SOUTH};
            case Z -> new Direction[] {Direction.EAST, Direction.UP};
        };
    }

    private static int drift(int current, int maximum, RandomSource random) {
        int candidate = current + random.nextInt(3) - 1;
        return Math.max(-maximum, Math.min(maximum, candidate));
    }

    private record Contact(BlockPos position, Direction normal) {
    }
}
