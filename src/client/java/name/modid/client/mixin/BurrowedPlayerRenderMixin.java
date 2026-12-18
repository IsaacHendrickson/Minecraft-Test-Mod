package name.modid.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;

import name.modid.effect.Burrowing;

/** Draws nothing at all for a burrowed player, so their armour and name are hidden too. */
@Mixin(EntityRenderDispatcher.class)
public abstract class BurrowedPlayerRenderMixin {
	@Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
	private void testmod$hideBurrowed(Entity entity, Frustum frustum, double x, double y, double z, float partialTick,
			CallbackInfoReturnable<Boolean> info) {
		if (Burrowing.isBurrowed(entity)) {
			info.setReturnValue(false);
		}
	}
}
