package name.modid.wand;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Where wands are made. Using it opens the {@link WandTableMenu}. */
public class WandTableBlock extends Block {
	private static final Component TITLE = Component.translatable("container.test-mod.wand_table");

	public WandTableBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!level.isClientSide()) {
			player.openMenu(new SimpleMenuProvider((containerId, inventory, user) ->
					new WandTableMenu(containerId, inventory, ContainerLevelAccess.create(level, pos)), TITLE));
		}
		return InteractionResult.SUCCESS;
	}
}
