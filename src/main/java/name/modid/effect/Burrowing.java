package name.modid.effect;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;

import name.modid.TestMod;

/**
 * The Burrowing potion. While you have the effect, sneaking on sand or gravel puts you under it:
 * nobody can see or attack you, and you move about as fast as walking. Let go of sneak to come up.
 *
 * <p>The potion recipes are in data/test-mod/recipe/brewing, and the blocks you can go under are in
 * data/test-mod/tags/block/burrowable.json.
 */
public final class Burrowing {
	// ----- Numbers you can tweak -----
	/** How long the potion lasts, in ticks (20 ticks = 1 second). */
	private static final int DURATION = 3 * 60 * 20;
	/** How long the redstone version lasts. */
	private static final int LONG_DURATION = 8 * 60 * 20;
	/** How long after attacking from below before you can go under again. */
	private static final int ATTACK_COOLDOWN = 40;
	/** How long you can be off the ground and stay under, for small drops. */
	private static final int AIR_GRACE = 6;
	/** Your size while under. The last number is how high your eyes are. */
	public static final EntityDimensions UNDER_SIZE = EntityDimensions.fixed(0.6f, 0.5f).withEyeHeight(0.3f);

	public static final TagKey<Block> BURROWABLE = TagKey.create(Registries.BLOCK, TestMod.id("burrowable"));

	public static final Holder<MobEffect> EFFECT = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT,
			TestMod.id("burrowing"), new MobEffect(MobEffectCategory.BENEFICIAL, 0xD9C48F) { });
	public static final Holder<Potion> POTION = Registry.registerForHolder(BuiltInRegistries.POTION,
			TestMod.id("burrowing"), new Potion("burrowing", new MobEffectInstance(EFFECT, DURATION)));
	public static final Holder<Potion> LONG_POTION = Registry.registerForHolder(BuiltInRegistries.POTION,
			TestMod.id("long_burrowing"), new Potion("burrowing", new MobEffectInstance(EFFECT, LONG_DURATION)));

	/** Whether a player is under right now. Sent to every client so they can hide that player. */
	private static final AttachmentType<Boolean> UNDER = AttachmentRegistry.create(TestMod.id("burrowed"),
			builder -> builder.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));
	/** Things only the server needs to remember about a player. */
	private static final AttachmentType<Progress> PROGRESS =
			AttachmentRegistry.createDefaulted(TestMod.id("burrow_progress"), Progress::new);

	// While under you sneak as fast as you walk, and can climb a whole block like the wurm does.
	private static final AttributeModifier SPEED = new AttributeModifier(
			TestMod.id("burrow_speed"), 0.7, AttributeModifier.Operation.ADD_VALUE);
	private static final AttributeModifier STEP = new AttributeModifier(
			TestMod.id("burrow_step"), 0.5, AttributeModifier.Operation.ADD_VALUE);

	private static final class Progress {
		private long readyAt;
		private int airTicks;
		private Vec3 lastPosition = Vec3.ZERO;
	}

	private Burrowing() {
	}

	public static void initialize() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			Entity attacker = source.getEntity();

			// Falling, fire, hunger and so on still hurt. Only attacks are dodged.
			if (attacker == null || attacker == entity) {
				return true;
			}

			if (isBurrowed(entity)) {
				return false;
			}

			// Striking from below brings you up, like the wurm's leap.
			if (attacker instanceof ServerPlayer player && isBurrowed(player)) {
				player.getAttachedOrCreate(PROGRESS).readyAt = player.level().getGameTime() + ATTACK_COOLDOWN;
				setBurrowed(player, false);
			}

			return true;
		});
	}

	public static boolean isBurrowed(Entity entity) {
		return entity instanceof Player && Boolean.TRUE.equals(entity.getAttached(UNDER));
	}

	/** Called every tick for every player, on the server. */
	public static void serverTick(ServerPlayer player) {
		Progress progress = player.getAttachedOrCreate(PROGRESS);
		boolean under = isBurrowed(player);
		boolean shouldBeUnder = shouldBeUnder(player, progress, under);

		if (shouldBeUnder != under) {
			setBurrowed(player, shouldBeUnder);
		} else if (under && player.position().distanceToSqr(progress.lastPosition) > 0.002) {
			spawnGround(player, 4, 0.3);
		}

		progress.lastPosition = player.position();
	}

	private static boolean shouldBeUnder(ServerPlayer player, Progress progress, boolean under) {
		if (!player.hasEffect(EFFECT) || !player.isShiftKeyDown() || !player.isAlive() || player.isSpectator()
				|| player.getAbilities().flying || player.isPassenger() || player.isInWater() || player.isFallFlying()
				|| player.level().getGameTime() < progress.readyAt) {
			return false;
		}

		if (player.onGround()) {
			progress.airTicks = 0;
			return player.level().getBlockState(player.getOnPos()).is(BURROWABLE);
		}

		// Stay under for the short drop down a block, so you do not pop up on every dune.
		return under && ++progress.airTicks <= AIR_GRACE
				&& player.level().getBlockState(player.blockPosition().below()).is(BURROWABLE);
	}

	private static void setBurrowed(ServerPlayer player, boolean under) {
		player.setAttached(UNDER, under);
		toggle(player, Attributes.SNEAKING_SPEED, SPEED, under);
		toggle(player, Attributes.STEP_HEIGHT, STEP, under);
		spawnGround(player, 40, 0.5);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.SHOVEL_FLATTEN.value(), SoundSource.PLAYERS, 1.0f, under ? 0.5f : 0.9f);
	}

	private static void toggle(ServerPlayer player, Holder<Attribute> attribute, AttributeModifier modifier, boolean on) {
		AttributeInstance instance = player.getAttribute(attribute);

		if (instance == null) {
			return;
		}

		Identifier id = modifier.id();
		instance.removeModifier(id);

		if (on) {
			instance.addTransientModifier(modifier);
		}
	}

	private static void spawnGround(ServerPlayer player, int count, double spread) {
		BlockState ground = player.level().getBlockState(player.getOnPos());

		if (!ground.isAir() && player.level() instanceof ServerLevel level) {
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
					player.getX(), player.getY() + 0.05, player.getZ(), count, spread, 0.02, spread, 0.05);
		}
	}
}
