package name.modid.wand;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

/**
 * Casts a wand's spell. The primary effect picks what gets hit and does the main thing, then the
 * secondary effects are applied to everything that was hit and to the caster. Spells never break blocks.
 */
public final class WandCaster {
	// ----- Numbers you can tweak (times are in ticks: 20 ticks = 1 second) -----
	private static final double RANGE = 24.0;
	private static final double BLINK_RANGE = 16.0;
	private static final double QUAKE_RANGE = 10.0;
	private static final float BLAST_POWER = 2.0f;
	private static final int FROST_TICKS = 5 * 20;
	/** What each level of a secondary effect adds. */
	private static final float POWER_PER_LEVEL = 0.25f;
	private static final double REACH_PER_LEVEL = 8.0;
	private static final double BURST_PER_LEVEL = 1.0;
	private static final double CHAIN_DISTANCE = 6.0;
	private static final float EMBER_SECONDS = 3.0f;
	private static final int VENOM_TICKS = 4 * 20;
	private static final int SNARE_TICKS = 4 * 20;
	private static final int REVEAL_TICKS = 10 * 20;
	private static final int SELF_TICKS = 4 * 20;
	/** Leech heals this much for each creature hit, for up to this many creatures. */
	private static final float LEECH_HEAL = 1.0f;
	private static final int LEECH_MAX_TARGETS = 3;

	private WandCaster() {
	}

	/** Where a spell landed, and the creature it hit there, if any. */
	private record Aim(Vec3 point, @Nullable LivingEntity hit) {
	}

	public static void cast(ServerLevel level, Player caster, WandEffects wand) {
		WandPrimary primary = wand.primary();
		float power = 1.0f + POWER_PER_LEVEL * wand.level(WandSecondary.POWER);
		double extraReach = REACH_PER_LEVEL * wand.level(WandSecondary.REACH);
		int burst = wand.level(WandSecondary.BURST);
		// Spells that hit a single creature need a little extra before a burst reaches anything else.
		double radius = primary.radius + burst * BURST_PER_LEVEL + (primary.radius == 0.0 && burst > 0 ? 1.0 : 0.0);
		Set<LivingEntity> targets = new LinkedHashSet<>();

		switch (primary) {
			case FIRE, FROST, LIGHTNING, GUST, BLAST -> {
				Aim aim = aim(level, caster, RANGE + extraReach);
				if (aim.hit() != null) {
					targets.add(aim.hit());
				}
				if (radius > 0.0) {
					targets.addAll(around(level, caster, aim.point(), radius));
				}
				land(level, caster, primary, aim.point(), power);
			}
			case BLINK -> {
				blink(level, caster, BLINK_RANGE + extraReach);
				targets.addAll(around(level, caster, caster.position(), radius));
			}
			case HEALING -> {
				heal(level, caster, primary.damage * power, radius);
				for (LivingEntity near : around(level, caster, caster.position(), radius)) {
					if (near instanceof Enemy) {
						targets.add(near);
					}
				}
			}
			case QUAKE -> targets.addAll(quake(level, caster, QUAKE_RANGE + extraReach, radius));
		}

		chain(level, caster, targets, wand.level(WandSecondary.CHAIN));
		for (LivingEntity target : targets) {
			strike(level, caster, primary, target, primary.damage * power);
			applyToTarget(caster, wand, target);
		}
		applyToCaster(caster, wand, targets.size());
	}

	// ----- Primary effects -----

	/** Shows the spell flying to where it lands, and does whatever happens at that spot. */
	private static void land(ServerLevel level, Player caster, WandPrimary primary, Vec3 point, float power) {
		Vec3 from = caster.getEyePosition().add(0.0, -0.3, 0.0);
		switch (primary) {
			case FIRE -> {
				trail(level, ParticleTypes.FLAME, from, point);
				sound(level, caster.position(), SoundEvents.FIRECHARGE_USE, 1.2f);
			}
			case FROST -> {
				trail(level, ParticleTypes.SNOWFLAKE, from, point);
				sound(level, caster.position(), SoundEvents.SNOWBALL_THROW, 0.6f);
				sound(level, point, SoundEvents.PLAYER_HURT_FREEZE, 1.2f);
			}
			case LIGHTNING -> {
				trail(level, ParticleTypes.ELECTRIC_SPARK, from, point);
				LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
				if (bolt != null) {
					// Only for show: the wand does the damage, so the bolt can't start fires or hit the caster.
					bolt.setVisualOnly(true);
					bolt.snapTo(point.x, point.y, point.z);
					level.addFreshEntity(bolt);
				}
			}
			case GUST -> {
				trail(level, ParticleTypes.CLOUD, from, point);
				level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0);
				sound(level, point, SoundEvents.WIND_CHARGE_BURST.value(), 1.0f);
			}
			case BLAST -> {
				trail(level, ParticleTypes.SMOKE, from, point);
				// NONE: hurts creatures without breaking any blocks. The caster isn't hurt by their own blast.
				level.explode(caster, point.x, point.y, point.z, BLAST_POWER * power, Level.ExplosionInteraction.NONE);
			}
			default -> { }
		}
	}

	/** Teleports the caster forwards, stopping short of walls. */
	private static void blink(ServerLevel level, Player caster, double range) {
		Vec3 start = caster.position();
		Vec3 look = caster.getLookAngle();
		Vec3 eye = caster.getEyePosition();
		BlockHitResult wall = clip(level, caster, eye, eye.add(look.scale(range)));
		double distance = wall.getLocation().distanceTo(eye);

		// Step back towards the caster until there is room to stand.
		for (double d = distance; d > 1.0; d -= 0.25) {
			Vec3 move = look.scale(d);
			// When aiming at the ground, feet go where the look lands rather than below it.
			for (double lift : new double[] {0.0, caster.getEyeHeight()}) {
				Vec3 to = start.add(move).add(0.0, lift, 0.0);
				if (level.getWorldBorder().isWithinBounds(BlockPos.containing(to))
						&& level.noCollision(caster, caster.getBoundingBox().move(to.subtract(start)))) {
					caster.stopRiding();
					trail(level, ParticleTypes.PORTAL, start.add(0.0, 1.0, 0.0), to.add(0.0, 1.0, 0.0));
					caster.teleportTo(to.x, to.y, to.z);
					caster.resetFallDistance();
					sound(level, to, SoundEvents.ENDERMAN_TELEPORT, 1.0f);
					return;
				}
			}
		}
		sound(level, start, SoundEvents.FIRE_EXTINGUISH, 1.5f);
	}

	/** Heals the caster and any players near them. */
	private static void heal(ServerLevel level, Player caster, float amount, double radius) {
		for (Player player : level.getEntitiesOfClass(Player.class, caster.getBoundingBox().inflate(radius))) {
			if (player != caster && player.isAlive() && !player.isSpectator()) {
				mend(level, player, amount);
			}
		}
		mend(level, caster, amount);
		sound(level, caster.position(), SoundEvents.PLAYER_LEVELUP, 1.6f);
	}

	private static void mend(ServerLevel level, Player player, float amount) {
		player.heal(amount);
		level.sendParticles(ParticleTypes.HEART, player.getX(), player.getY() + 1.2, player.getZ(), 6, 0.5, 0.5, 0.5, 0.0);
	}

	/** Sends a line of bursting ground out from the caster's feet, and returns whoever is standing on it. */
	private static Set<LivingEntity> quake(ServerLevel level, Player caster, double range, double radius) {
		Set<LivingEntity> hit = new LinkedHashSet<>();
		Vec3 look = caster.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0.0, look.z);
		if (flat.lengthSqr() < 1.0E-4) {
			// Looking straight up or down.
			return hit;
		}
		Vec3 step = flat.normalize();
		BlockPos ground = caster.blockPosition().below();

		for (int i = 1; i <= range; i++) {
			Vec3 at = caster.position().add(step.scale(i));
			ground = groundNear(level, BlockPos.containing(at.x, ground.getY(), at.z));
			if (ground == null) {
				// A wall or a drop stops it.
				break;
			}
			BlockState state = level.getBlockState(ground);
			double top = ground.getY() + 1.0;
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, top + 0.2, at.z, 25, 0.5, 0.3, 0.5, 0.15);
			AABB box = new AABB(at.x - radius, top - 1.0, at.z - radius, at.x + radius, top + 2.0, at.z + radius);
			hit.addAll(level.getEntitiesOfClass(LivingEntity.class, box, entity -> canHit(caster, entity)));
		}
		sound(level, caster.position(), SoundEvents.WARDEN_ATTACK_IMPACT, 0.6f);
		return hit;
	}

	/** The solid block with open space above it at this spot, looking one block up and two down. */
	private static @Nullable BlockPos groundNear(ServerLevel level, BlockPos pos) {
		for (int dy = 1; dy >= -2; dy--) {
			BlockPos at = pos.above(dy);
			if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()
					&& level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()) {
				return at;
			}
		}
		return null;
	}

	/** Damage, plus what the primary effect does to each creature. */
	private static void strike(ServerLevel level, Player caster, WandPrimary primary, LivingEntity target, float damage) {
		if (primary != WandPrimary.HEALING && damage > 0.0f) {
			target.hurtServer(level, caster.damageSources().indirectMagic(caster, caster), damage);
		}
		switch (primary) {
			case FIRE -> target.igniteForSeconds(4.0f);
			case FROST -> {
				target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, FROST_TICKS, 2), caster);
				if (target.canFreeze()) {
					target.setTicksFrozen(target.getTicksRequiredToFreeze() + FROST_TICKS);
				}
			}
			case GUST -> shove(target, away(caster, target).scale(1.6).add(0.0, 0.5, 0.0));
			case QUAKE -> shove(target, new Vec3(0.0, 0.8, 0.0));
			default -> { }
		}
	}

	// ----- Secondary effects -----

	private static void applyToTarget(Player caster, WandEffects wand, LivingEntity target) {
		int ember = wand.level(WandSecondary.EMBER);
		if (ember > 0) {
			target.igniteForSeconds(EMBER_SECONDS * ember + (wand.primary() == WandPrimary.FIRE ? 4.0f : 0.0f));
		}
		int push = wand.level(WandSecondary.PUSH);
		if (push > 0) {
			shove(target, away(caster, target).scale(0.6 * push).add(0.0, 0.2, 0.0));
		}
		int venom = wand.level(WandSecondary.VENOM);
		effect(target, caster, MobEffects.POISON, VENOM_TICKS * venom, venom > 0 ? 1 : 0);
		int snare = wand.level(WandSecondary.SNARE);
		effect(target, caster, MobEffects.SLOWNESS, SNARE_TICKS, snare > 0 ? snare + 1 : 0);
		int reveal = wand.level(WandSecondary.REVEAL);
		effect(target, caster, MobEffects.GLOWING, REVEAL_TICKS * reveal, reveal > 0 ? 1 : 0);
	}

	private static void applyToCaster(Player caster, WandEffects wand, int hits) {
		int leech = wand.level(WandSecondary.LEECH);
		if (leech > 0 && hits > 0) {
			caster.heal(LEECH_HEAL * leech * Math.min(hits, LEECH_MAX_TARGETS));
		}
		effect(caster, caster, MobEffects.SPEED, SELF_TICKS, wand.level(WandSecondary.HASTE));
		int feather = wand.level(WandSecondary.FEATHER);
		effect(caster, caster, MobEffects.SLOW_FALLING, SELF_TICKS * feather, feather > 0 ? 1 : 0);
		int ward = wand.level(WandSecondary.WARD);
		effect(caster, caster, MobEffects.RESISTANCE, SELF_TICKS * ward, ward > 0 ? 1 : 0);
	}

	/** Gives an effect of the given strength (1 is the first level). Does nothing for strength 0. */
	private static void effect(LivingEntity target, Player caster, Holder<MobEffect> effect, int ticks, int strength) {
		if (strength > 0) {
			target.addEffect(new MobEffectInstance(effect, ticks, strength - 1), caster);
		}
	}

	/** Jumps from the last creature hit to the nearest monster that hasn't been hit yet, once per level. */
	private static void chain(ServerLevel level, Player caster, Set<LivingEntity> targets, int jumps) {
		LivingEntity last = null;
		for (LivingEntity target : targets) {
			last = target;
		}
		for (int i = 0; i < jumps && last != null; i++) {
			LivingEntity from = last;
			Optional<LivingEntity> next = around(level, caster, from.position(), CHAIN_DISTANCE).stream()
					.filter(entity -> entity instanceof Enemy && !targets.contains(entity) && from.hasLineOfSight(entity))
					.min(Comparator.comparingDouble(from::distanceToSqr));
			if (next.isEmpty()) {
				return;
			}
			last = next.get();
			targets.add(last);
			trail(level, ParticleTypes.ELECTRIC_SPARK, middle(from), middle(last));
		}
	}

	// ----- Helpers -----

	/** Follows the caster's look to the first creature or block in the way. */
	private static Aim aim(ServerLevel level, Player caster, double range) {
		Vec3 eye = caster.getEyePosition();
		Vec3 end = clip(level, caster, eye, eye.add(caster.getLookAngle().scale(range))).getLocation();
		LivingEntity closest = null;
		Vec3 point = end;
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(1.0),
				entity -> canHit(caster, entity))) {
			AABB box = entity.getBoundingBox().inflate(0.3);
			Vec3 hit = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
			if (hit != null && (closest == null || hit.distanceToSqr(eye) < point.distanceToSqr(eye))) {
				closest = entity;
				point = hit;
			}
		}
		return new Aim(point, closest);
	}

	private static BlockHitResult clip(ServerLevel level, Player caster, Vec3 from, Vec3 to) {
		BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
		if (hit.getType() == HitResult.Type.MISS) {
			return hit;
		}
		// Stop just in front of the block, so effects there aren't inside it.
		return new BlockHitResult(hit.getLocation().add(from.subtract(to).normalize().scale(0.1)), hit.getDirection(), hit.getBlockPos(), false);
	}

	private static List<LivingEntity> around(ServerLevel level, Player caster, Vec3 center, double radius) {
		return level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(center, radius * 2, radius * 2, radius * 2),
				entity -> canHit(caster, entity) && entity.getBoundingBox().distanceToSqr(center) <= radius * radius);
	}

	/** Spells pass over the caster, their pets, armour stands, and players they aren't allowed to fight. */
	private static boolean canHit(Player caster, LivingEntity entity) {
		if (entity == caster || !entity.isAlive() || entity.isSpectator() || entity instanceof ArmorStand) {
			return false;
		}
		if (entity instanceof Player player && (player.isCreative() || !caster.canHarmPlayer(player))) {
			return false;
		}
		return !(entity instanceof OwnableEntity pet && pet.getOwner() == caster);
	}

	private static Vec3 away(Player caster, LivingEntity target) {
		Vec3 flat = target.position().subtract(caster.position()).multiply(1.0, 0.0, 1.0);
		return flat.lengthSqr() < 1.0E-4 ? Vec3.ZERO : flat.normalize();
	}

	private static void shove(LivingEntity target, Vec3 push) {
		double resisted = Math.clamp(1.0 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 0.0, 1.0);
		target.push(push.x * resisted, push.y * resisted, push.z * resisted);
		// Players move themselves, so they have to be told about the push.
		target.syncVelocity = true;
	}

	private static Vec3 middle(LivingEntity entity) {
		return entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
	}

	private static void trail(ServerLevel level, ParticleOptions particle, Vec3 from, Vec3 to) {
		Vec3 path = to.subtract(from);
		int steps = Math.max(1, (int) (path.length() * 2.0));
		for (int i = 1; i <= steps; i++) {
			Vec3 at = from.add(path.scale((double) i / steps));
			level.sendParticles(particle, at.x, at.y, at.z, 2, 0.05, 0.05, 0.05, 0.01);
		}
		level.sendParticles(particle, to.x, to.y, to.z, 20, 0.3, 0.3, 0.3, 0.05);
	}

	private static void sound(ServerLevel level, Vec3 at, SoundEvent sound, float pitch) {
		level.playSound(null, at.x, at.y, at.z, sound, SoundSource.PLAYERS, 1.0f, pitch);
	}
}
