package name.modid.block;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

import name.modid.world.DungeonPuzzles;

/**
 * A "lights out" floor tile. Using one flips it and the four tiles beside it between lit and dark.
 * When every tile in the grid is lit, the vault next to it opens.
 */
public class RuneTileBlock extends Block {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	public RuneTileBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(LIT, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIT);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level instanceof ServerLevel serverLevel) {
			press(serverLevel, pos);
		}
		return InteractionResult.SUCCESS;
	}

	/** Flips the tile at {@code pos} and its neighbours, then opens the vault if every tile is lit. */
	public static void press(ServerLevel level, BlockPos pos) {
		flip(level, pos);
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			flip(level, pos.relative(direction));
		}
		level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 0.8f + level.getRandom().nextFloat() * 0.4f);

		List<BlockPos> grid = DungeonPuzzles.connected(level, pos, ModBlocks.RUNE_TILE);
		for (BlockPos tile : grid) {
			if (!level.getBlockState(tile).getValue(LIT)) {
				return;
			}
		}
		DungeonPuzzles.openVault(level, grid);
	}

	private static void flip(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.is(ModBlocks.RUNE_TILE)) {
			level.setBlock(pos, state.setValue(LIT, !state.getValue(LIT)), Block.UPDATE_ALL);
		}
	}

	/** Every tile position that {@link #press} would flip, for the dungeon generator's scrambling. */
	public static List<BlockPos> affected(BlockPos pos) {
		List<BlockPos> out = new ArrayList<>(5);
		out.add(pos);
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			out.add(pos.relative(direction));
		}
		return out;
	}
}
