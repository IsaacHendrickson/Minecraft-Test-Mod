package name.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;

import name.modid.effect.Burrowing;

/** A burrowed player is very low, so they see from just above the ground. */
@Mixin(Avatar.class)
public abstract class AvatarBurrowMixin {
	@Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
	private void testmod$lowWhileBurrowed(Pose pose, CallbackInfoReturnable<EntityDimensions> info) {
		if (Burrowing.isBurrowed((Entity) (Object) this)) {
			info.setReturnValue(Burrowing.UNDER_SIZE);
		}
	}
}
