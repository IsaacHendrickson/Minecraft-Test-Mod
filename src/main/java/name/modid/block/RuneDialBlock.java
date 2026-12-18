package name.modid.block;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

import name.modid.world.DungeonPuzzles;

/**
 * One wheel of a combination lock, set into a wall. Using it turns it to the next glyph. When every
 * dial in the room shows the same glyph as the hidden rune key in the wall under it, the room's vault
 * opens. Each dial has a coloured marker block above it; the tablet above the same marker, somewhere
 * else in the dungeon, shows that dial's glyph.
 */
public class RuneDialBlock extends Block {
	public static final int GLYPHS = 4;
	/** How far apart the dials of one lock can be. They're spread around the walls of the vault room. */
	public static final int DIAL_RANGE = 16;
	public static final IntegerProperty GLYPH = IntegerProperty.create("glyph", 0, GLYPHS - 1);

	public RuneDialBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(GLYPH, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(GLYPH);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level instanceof ServerLevel serverLevel) {
			turn(serverLevel, pos);
		}
		return InteractionResult.SUCCESS;
	}

	/** Turns the dial at {@code pos} one glyph on, then opens the vault if the whole row matches. */
	public static void turn(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.is(ModBlocks.RUNE_DIAL)) {
			return;
		}
		int glyph = (state.getValue(GLYPH) + 1) % GLYPHS;
		level.setBlock(pos, state.setValue(GLYPH, glyph), Block.UPDATE_ALL);
		level.playSound(null, pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 1.0f, 0.6f + glyph * 0.15f);

		List<BlockPos> dials = DungeonPuzzles.nearby(level, pos, ModBlocks.RUNE_DIAL, DIAL_RANGE);
		for (BlockPos dial : dials) {
			if (keyGlyph(level, dial) != level.getBlockState(dial).getValue(GLYPH)) {
				return;
			}
		}
		DungeonPuzzles.openVaultAmong(level, dials);
	}

	/** The glyph the dial at {@code pos} has to show, or -1 if there is no key under it. */
	public static int keyGlyph(ServerLevel level, BlockPos dial) {
		BlockState key = level.getBlockState(dial.below());
		return key.is(ModBlocks.RUNE_KEY) ? key.getValue(GLYPH) : -1;
	}
}
