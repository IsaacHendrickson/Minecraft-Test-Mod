package name.modid.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/** A carved glyph on a wall. A row of these is the answer to a row of rune dials. */
public class RuneTabletBlock extends Block {
	public RuneTabletBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(RuneDialBlock.GLYPH, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(RuneDialBlock.GLYPH);
	}
}
