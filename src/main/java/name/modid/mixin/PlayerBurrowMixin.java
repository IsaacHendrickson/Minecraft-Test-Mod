package name.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import name.modid.effect.Burrowing;

@Mixin(Player.class)
public abstract class PlayerBurrowMixin {
	@Unique
	private boolean testmod$wasBurrowed;

	@Inject(method = "tick", at = @At("HEAD"))
	private void testmod$updateBurrowing(CallbackInfo info) {
		Player player = (Player) (Object) this;

		if (player instanceof ServerPlayer serverPlayer) {
			Burrowing.serverTick(serverPlayer);
		}

		// Both the server and the client need to shrink or regrow the player.
		boolean burrowed = Burrowing.isBurrowed(player);

		if (burrowed != this.testmod$wasBurrowed) {
			this.testmod$wasBurrowed = burrowed;
			player.refreshDimensions();
		}
	}
}
