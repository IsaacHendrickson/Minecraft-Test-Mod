package name.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import name.modid.effect.Burrowing;

/** Mobs cannot spot or keep chasing a burrowed player. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityBurrowMixin {
	@Inject(method = "canBeSeenByAnyone", at = @At("HEAD"), cancellable = true)
	private void testmod$hiddenWhileBurrowed(CallbackInfoReturnable<Boolean> info) {
		if (Burrowing.isBurrowed((Entity) (Object) this)) {
			info.setReturnValue(false);
		}
	}
}
