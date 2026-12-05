package dev.sakhno.regnum.nations.kingdom;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Spatial integrity checks for active and preparing sieges:
 * - Prevents capturing/contesting through solid walls or from sealed basements/roofs.
 * - Detects sealed/bunkered obelisks that have no walkable access path beyond the capture perimeter.
 * - Locks construction in the immediate obelisk zone while a siege is preparing or active.
 */
public final class SiegeZone {
    public static final int MAX_VERTICAL_DELTA = 4;
    public static final int PERIMETER_VERTICAL_DELTA = 8;
    public static final int FORTIFICATION_LOCK_RADIUS = WarfareConfig.CAPTURE_RADIUS;
    public static final int OPEN_ACCESS_RADIUS = WarfareConfig.CAPTURE_RADIUS + 4;
    private static final int PLAYER_BFS_LIMIT = 512;
    private static final int ACCESS_BFS_LIMIT = 2048;
    private static final int[][] HORIZONTAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private SiegeZone() { }

    /** True when building/breaking/fluid/piston mutations at pos are frozen by a live or preparing siege. */
    public static boolean blocksConstruction(ServerLevel level, BlockPos pos) {
        KingdomSavedData data = KingdomService.get(level.getServer()).data();
        if (!data.available() || !data.warfare.available()) return false;
        String dim = level.dimension().location().toString();
        for (var record : data.warfare.activeRecords()) {
            if (!record.siege() || !dim.equals(record.dimension())) continue;
            BlockPos obelisk = record.pos();
            if (Math.abs(pos.getX() - obelisk.getX()) <= FORTIFICATION_LOCK_RADIUS
                    && Math.abs(pos.getZ() - obelisk.getZ()) <= FORTIFICATION_LOCK_RADIUS
                    && Math.abs(pos.getY() - obelisk.getY()) <= MAX_VERTICAL_DELTA) {
                return true;
            }
        }
        return false;
    }

    /** Normal siege participation: in radius, within vertical band, clear LOS, and locally walkable to the obelisk. */
    public static boolean canParticipate(ServerLevel level, BlockPos obeliskPos, ServerPlayer player) {
        double maxSq = (double) WarfareConfig.CAPTURE_RADIUS * WarfareConfig.CAPTURE_RADIUS;
        if (player.distanceToSqr(Vec3.atCenterOf(obeliskPos)) > maxSq) return false;
        if (Math.abs(player.getY() - obeliskPos.getY()) > MAX_VERTICAL_DELTA) return false;
        if (!hasObeliskLineOfSight(level, obeliskPos, player)) return false;
        return hasWalkablePathToObelisk(level, obeliskPos, player.blockPosition());
    }

    /** Fallback participation when the defender has sealed/bunkered the obelisk against physical entry. */
    public static boolean canParticipatePerimeter(BlockPos obeliskPos, ServerPlayer player) {
        double maxSq = (double) WarfareConfig.AREA_RADIUS * WarfareConfig.AREA_RADIUS;
        return player.distanceToSqr(Vec3.atCenterOf(obeliskPos)) <= maxSq
                && Math.abs(player.getY() - obeliskPos.getY()) <= PERIMETER_VERTICAL_DELTA;
    }

    /**
     * Verifies that at least one standable spot adjacent to the obelisk has a continuous walkable path
     * out to OPEN_ACCESS_RADIUS (outside the immediate capture perimeter).
     */
    public static boolean isObeliskAccessible(ServerLevel level, BlockPos obeliskPos) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos start = obeliskPos.offset(dx, dy, dz);
                    if (isStandable(level, start) && visited.add(start)) {
                        queue.add(start);
                    }
                }
            }
        }
        if (queue.isEmpty()) return false;

        int expanded = 0;
        while (!queue.isEmpty() && expanded < ACCESS_BFS_LIMIT) {
            BlockPos current = queue.removeFirst();
            expanded++;
            int distX = Math.abs(current.getX() - obeliskPos.getX());
            int distZ = Math.abs(current.getZ() - obeliskPos.getZ());
            if (Math.max(distX, distZ) >= OPEN_ACCESS_RADIUS) {
                return true;
            }
            for (int[] dir : HORIZONTAL) {
                int nx = current.getX() + dir[0];
                int nz = current.getZ() + dir[1];
                if (Math.abs(nx - obeliskPos.getX()) > OPEN_ACCESS_RADIUS
                        || Math.abs(nz - obeliskPos.getZ()) > OPEN_ACCESS_RADIUS) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = current.getY() + dy;
                    if (Math.abs(ny - obeliskPos.getY()) > MAX_VERTICAL_DELTA + 2) continue;
                    BlockPos next = new BlockPos(nx, ny, nz);
                    if (visited.contains(next)) continue;
                    if (canStep(level, current, next, dy) && visited.add(next)) {
                        queue.addLast(next);
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasObeliskLineOfSight(ServerLevel level, BlockPos obeliskPos, ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(obeliskPos);
        Vec3[] targets = {
                center,
                center.add(0.0, 0.55, 0.0),
                center.add(0.52, 0.15, 0.0),
                center.add(-0.52, 0.15, 0.0),
                center.add(0.0, 0.15, 0.52),
                center.add(0.0, 0.15, -0.52)
        };
        for (Vec3 target : targets) {
            BlockHitResult hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(obeliskPos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWalkablePathToObelisk(ServerLevel level, BlockPos obeliskPos, BlockPos playerPos) {
        BlockPos start = isStandable(level, playerPos) ? playerPos
                : isStandable(level, playerPos.above()) ? playerPos.above()
                : isStandable(level, playerPos.below()) ? playerPos.below() : null;
        if (start == null) return false;
        if (adjacentToObelisk(obeliskPos, start)) return true;

        int maxHoriz = WarfareConfig.CAPTURE_RADIUS + 1;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        queue.add(start);
        visited.add(start);

        int expanded = 0;
        while (!queue.isEmpty() && expanded < PLAYER_BFS_LIMIT) {
            BlockPos current = queue.removeFirst();
            expanded++;
            for (int[] dir : HORIZONTAL) {
                int nx = current.getX() + dir[0];
                int nz = current.getZ() + dir[1];
                if (Math.abs(nx - obeliskPos.getX()) > maxHoriz
                        || Math.abs(nz - obeliskPos.getZ()) > maxHoriz) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = current.getY() + dy;
                    if (Math.abs(ny - obeliskPos.getY()) > MAX_VERTICAL_DELTA + 1) continue;
                    BlockPos next = new BlockPos(nx, ny, nz);
                    if (visited.contains(next)) continue;
                    if (!canStep(level, current, next, dy)) continue;
                    if (adjacentToObelisk(obeliskPos, next)) return true;
                    visited.add(next);
                    queue.addLast(next);
                }
            }
        }
        return false;
    }

    private static boolean adjacentToObelisk(BlockPos obeliskPos, BlockPos pos) {
        return Math.abs(pos.getX() - obeliskPos.getX()) <= 1
                && Math.abs(pos.getZ() - obeliskPos.getZ()) <= 1
                && Math.abs(pos.getY() - obeliskPos.getY()) <= 1
                && !pos.equals(obeliskPos);
    }

    private static boolean canStep(ServerLevel level, BlockPos from, BlockPos to, int dy) {
        if (!isStandable(level, to)) return false;
        if (dy > 0) return isPassable(level, from.above(2));
        if (dy < 0) return isPassable(level, to.above(2));
        return true;
    }

    private static boolean isStandable(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        if (!isPassable(level, pos) || !isPassable(level, pos.above())) return false;
        BlockPos below = pos.below();
        BlockState floor = level.getBlockState(below);
        if (floor.getFluidState().is(FluidTags.LAVA)) return false;
        return !floor.getCollisionShape(level, below).isEmpty();
    }

    private static boolean isPassable(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.getFluidState().is(FluidTags.LAVA)) return false;
        if (state.getCollisionShape(level, pos).isEmpty()) return true;
        if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.OPEN)) return true;
        if (state.getBlock() instanceof FenceGateBlock && state.getValue(FenceGateBlock.OPEN)) return true;
        return state.getBlock() instanceof TrapDoorBlock && state.getValue(TrapDoorBlock.OPEN);
    }
}
