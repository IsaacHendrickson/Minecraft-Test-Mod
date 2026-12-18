package name.modid.world;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import name.modid.block.ModBlocks;

/** Shared logic for the dungeon puzzles. */
public final class DungeonPuzzles {
	/**
	 * How far from a puzzle's blocks to look for its vault seal. The generator always puts the vault
	 * within this distance, and puzzles are far enough apart that they never open each other's vaults.
	 */
	public static final int SEAL_RANGE = 4;
	/** Stops a runaway search if someone builds a giant field of puzzle blocks. */
	private static final int MAX_PUZZLE_BLOCKS = 64;

	private DungeonPuzzles() {
	}

	/** All blocks of type {@code block} joined to {@code start} side by side on the same level. */
	public static List<BlockPos> connected(ServerLevel level, BlockPos start, Block block) {
		List<BlockPos> found = new ArrayList<>();
		Set<BlockPos> seen = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		queue.add(start.immutable());
		seen.add(start.immutable());
		while (!queue.isEmpty() && found.size() < MAX_PUZZLE_BLOCKS) {
			BlockPos pos = queue.poll();
			if (!level.getBlockState(pos).is(block)) {
				continue;
			}
			found.add(pos);
			for (Direction direction : Direction.Plane.HORIZONTAL) {
				BlockPos next = pos.relative(direction);
				if (seen.add(next)) {
					queue.add(next);
				}
			}
		}
		return found;
	}

	/** All blocks of type {@code block} within {@code range} blocks across (and 4 up or down) of {@code center}. */
	public static List<BlockPos> nearby(ServerLevel level, BlockPos center, Block block, int range) {
		List<BlockPos> found = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-range, -4, -range), center.offset(range, 4, range))) {
			if (level.getBlockState(pos).is(block)) {
				found.add(pos.immutable());
			}
		}
		return found;
	}

	/**
	 * Removes every vault seal inside the box around the given puzzle blocks (grown by one block).
	 * Used for dials, which sit in the walls all round the vault room.
	 */
	public static int openVaultAmong(ServerLevel level, List<BlockPos> puzzle) {
		if (puzzle.isEmpty()) {
			return 0;
		}
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (BlockPos pos : puzzle) {
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX());
			maxY = Math.max(maxY, pos.getY());
			maxZ = Math.max(maxZ, pos.getZ());
		}
		List<BlockPos> seals = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(minX - 1, minY - 3, minZ - 1, maxX + 1, maxY + 3, maxZ + 1)) {
			if (level.getBlockState(pos).is(ModBlocks.VAULT_SEAL)) {
				seals.add(pos.immutable());
			}
		}
		return removeSeals(level, seals);
	}

	/** Removes every vault seal near the given puzzle blocks. Returns how many seal blocks were opened. */
	public static int openVault(ServerLevel level, List<BlockPos> puzzle) {
		Set<BlockPos> seals = new HashSet<>();
		for (BlockPos pos : puzzle) {
			for (BlockPos near : BlockPos.betweenClosed(pos.offset(-SEAL_RANGE, -3, -SEAL_RANGE), pos.offset(SEAL_RANGE, 3, SEAL_RANGE))) {
				if (level.getBlockState(near).is(ModBlocks.VAULT_SEAL)) {
					seals.add(near.immutable());
				}
			}
		}
		return removeSeals(level, seals);
	}

	private static int removeSeals(ServerLevel level, java.util.Collection<BlockPos> seals) {
		for (BlockPos seal : seals) {
			level.setBlock(seal, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			level.sendParticles(ParticleTypes.ENCHANT, seal.getX() + 0.5, seal.getY() + 0.5, seal.getZ() + 0.5, 12, 0.4, 0.4, 0.4, 0.5);
		}
		if (!seals.isEmpty()) {
			BlockPos at = seals.iterator().next();
			level.playSound(null, at, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.2f);
			level.playSound(null, at, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.0f, 0.6f);
		}
		return seals.size();
	}
}
