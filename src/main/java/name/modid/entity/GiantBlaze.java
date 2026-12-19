package name.modid.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A huge blaze head with a ring of ordinary blazes circling it where a blaze's rods would be.
 *
 * <p>While any blaze is still circling, the boss takes only a fraction of the damage dealt to it,
 * so the fight is about shooting down the ring. It grows a new blaze back every so often.
 * Below half health it gets angry: the ring spins faster, it fires bursts of fireballs
 * in every direction, and it hurls blazes from the ring at its target.
 */
public class GiantBlaze extends Blaze {
	// ----- Numbers you can tweak -----
	/** How many blazes circle it at the start. */
	public static final int RING_SIZE = 6;
	/** How many it can have once it is below half health. */
	private static final int ANGRY_RING_SIZE = 8;
	/** How much of each hit it takes while shielded by its ring. 0.2 is a fifth. */
	public static final float SHIELDED_DAMAGE = 0.2f;
	/** How far the ring sits from its side, in blocks. */
	private static final double RING_GAP = 2.5;
	/** How long one lap of the ring takes, in ticks (20 ticks = 1 second). */
	private static final int LAP_TIME = 120;
	/** How long one lap takes once it is angry, in ticks. */
	private static final int ANGRY_LAP_TIME = 60;
	/** How long it takes to grow one missing blaze back, in ticks. */
	private static final int REGROW_TIME = 300;
	/** Time between fireball bursts once it is angry, in ticks. */
	private static final int BURST_TIME = 160;
	/** How many fireballs each burst has. */
	private static final int BURST_SIZE = 16;
	/** Time between hurling blazes at its target once it is angry, in ticks. */
	private static final int HURL_TIME = 200;

	/** Every blaze in its ring carries this tag, so the ring survives saving and loading. */
	private static final String RING_TAG_PREFIX = "test-mod.giant_blaze_ring.";
	/** Put on the boss once it has made its first ring, so loading it again does not make another. */
	private static final String SUMMONED_TAG = "test-mod.ring_summoned";

	private final ServerBossEvent bossBar = new ServerBossEvent(UUID.randomUUID(), this.getDisplayName(),
			BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
	private final List<Blaze> ring = new ArrayList<>();
	private boolean ringLoaded;
	private int regrowTicks;
	private int burstTicks = BURST_TIME;
	private int hurlTicks = HURL_TIME;

	public GiantBlaze(EntityType<? extends GiantBlaze> type, Level level) {
		super(type, level);
		this.xpReward = 100;
		this.setPersistenceRequired();
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Blaze.createAttributes()
				.add(Attributes.MAX_HEALTH, 300.0)
				.add(Attributes.ATTACK_DAMAGE, 10.0)
				.add(Attributes.ARMOR, 6.0)
				.add(Attributes.FOLLOW_RANGE, 64.0)
				.add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
				// Three times as big as its 1-block hitbox, and drawn three times as big too.
				.add(Attributes.SCALE, 3.0);
	}

	public boolean isAngry() {
		return this.getHealth() <= this.getMaxHealth() / 2.0f;
	}

	/** The blazes circling it right now. Only filled in on the server. */
	public List<Blaze> getRing() {
		return this.ring;
	}

	private String ringTag() {
		return RING_TAG_PREFIX + this.getUUID();
	}

	// ----- The ring -----

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);

		if (!this.ringLoaded) {
			this.loadRing(level);
		}

		this.ring.removeIf(blaze -> !blaze.isAlive() || blaze.level() != level);
		int maxRing = this.isAngry() ? ANGRY_RING_SIZE : RING_SIZE;

		if (this.ring.size() < maxRing && ++this.regrowTicks >= REGROW_TIME) {
			this.regrowTicks = 0;
			this.addToRing(level);
		}

		this.moveRing();
		LivingEntity target = this.getTarget();

		if (this.isAngry() && target != null && target.isAlive()) {
			if (--this.burstTicks <= 0) {
				this.burstTicks = BURST_TIME;
				this.fireBurst(level);
			}

			if (--this.hurlTicks <= 0 && !this.ring.isEmpty()) {
				this.hurlTicks = HURL_TIME;
				this.hurl(level, target);
			}
		}

		this.bossBar.setProgress(this.getHealth() / this.getMaxHealth());
		this.bossBar.setColor(this.isAngry() ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
	}

	/** Finds its ring again after loading, or makes the first one. */
	private void loadRing(ServerLevel level) {
		this.ringLoaded = true;
		String tag = this.ringTag();
		this.ring.addAll(level.getEntitiesOfClass(Blaze.class, this.getBoundingBox().inflate(16.0),
				blaze -> blaze != this && blaze.getTags().contains(tag)));

		if (!this.getTags().contains(SUMMONED_TAG)) {
			this.addTag(SUMMONED_TAG);

			for (int i = this.ring.size(); i < RING_SIZE; i++) {
				this.addToRing(level);
			}
		}
	}

	private void addToRing(ServerLevel level) {
		Blaze blaze = EntityTypes.BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED);

		if (blaze == null) {
			return;
		}

		Vec3 center = this.ringCenter();
		blaze.snapTo(center.x, center.y, center.z, this.getYRot(), 0.0f);
		blaze.addTag(this.ringTag());
		blaze.setPersistenceRequired();
		blaze.setNoGravity(true);
		level.addFreshEntity(blaze);
		this.ring.add(blaze);

		level.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 30, 0.5, 0.5, 0.5, 0.1);
		this.playSound(SoundEvents.BLAZE_SHOOT, 2.0f, 0.5f);
	}

	private Vec3 ringCenter() {
		return this.position().add(0.0, this.getBbHeight() * 0.5, 0.0);
	}

	/** Puts every blaze in the ring at its place on the circle, spaced evenly. */
	private void moveRing() {
		if (this.ring.isEmpty()) {
			return;
		}

		Vec3 center = this.ringCenter();
		double radius = this.getBbWidth() * 0.5 + RING_GAP;
		int lap = this.isAngry() ? ANGRY_LAP_TIME : LAP_TIME;
		float start = (this.tickCount % lap) * Mth.TWO_PI / lap;

		for (int i = 0; i < this.ring.size(); i++) {
			Blaze blaze = this.ring.get(i);
			float angle = start + i * Mth.TWO_PI / this.ring.size();
			// Each one bobs up and down a little, out of step with its neighbours.
			double bob = Mth.sin(this.tickCount * 0.1f + i * 1.7f) * 0.6;
			double x = center.x + Mth.cos(angle) * radius;
			double y = center.y - blaze.getBbHeight() * 0.5 + bob;
			double z = center.z + Mth.sin(angle) * radius;
			blaze.setPos(x, y, z);
			blaze.setDeltaMovement(Vec3.ZERO);
			blaze.fallDistance = 0.0;
		}
	}

	/** Fires a flat ring of fireballs outwards in every direction. */
	private void fireBurst(ServerLevel level) {
		Vec3 center = this.ringCenter();
		this.playSound(SoundEvents.BLAZE_SHOOT, 3.0f, 0.6f);

		for (int i = 0; i < BURST_SIZE; i++) {
			float angle = i * Mth.TWO_PI / BURST_SIZE;
			Vec3 direction = new Vec3(Mth.cos(angle), -0.1, Mth.sin(angle));
			SmallFireball fireball = new SmallFireball(level, this, direction);
			fireball.setPos(center.x + direction.x * (this.getBbWidth() * 0.5 + 0.5), center.y, center.z + direction.z * (this.getBbWidth() * 0.5 + 0.5));
			level.addFreshEntity(fireball);
		}
	}

	/** Lets go of the blaze in the ring closest to the target and throws it straight at it. */
	private void hurl(ServerLevel level, LivingEntity target) {
		Blaze closest = null;

		for (Blaze blaze : this.ring) {
			if (closest == null || blaze.distanceToSqr(target) < closest.distanceToSqr(target)) {
				closest = blaze;
			}
		}

		this.release(closest);
		closest.setTarget(target);
		closest.setDeltaMovement(target.getEyePosition().subtract(closest.position()).normalize().scale(1.2));
		closest.igniteForSeconds(5.0f);
		level.sendParticles(ParticleTypes.FLAME, closest.getX(), closest.getY(0.5), closest.getZ(), 20, 0.3, 0.3, 0.3, 0.05);
		this.playSound(SoundEvents.BLAZE_AMBIENT, 3.0f, 0.5f);
	}

	/** Lets a blaze leave the ring and act like any other blaze. */
	private void release(Blaze blaze) {
		this.ring.remove(blaze);
		blaze.removeTag(this.ringTag());
		blaze.setNoGravity(false);
	}

	// ----- Shield, death and the boss bar -----

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		boolean shielded = !this.ring.isEmpty() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);

		if (shielded && source.getEntity() != null) {
			Vec3 center = this.ringCenter();
			level.sendParticles(ParticleTypes.ENCHANTED_HIT, center.x, center.y, center.z, 20, 1.0, 1.0, 1.0, 0.2);
		}

		return super.hurtServer(level, source, shielded ? amount * SHIELDED_DAMAGE : amount);
	}

	@Override
	public void die(DamageSource source) {
		super.die(source);

		// With the boss gone, its ring flies off as ordinary blazes.
		for (Blaze blaze : List.copyOf(this.ring)) {
			this.release(blaze);
		}
	}

	@Override
	public void remove(RemovalReason reason) {
		super.remove(reason);

		// Killed with /kill or despawned on peaceful: take the ring with it.
		if (reason == RemovalReason.KILLED || reason == RemovalReason.DISCARDED) {
			for (Blaze blaze : this.ring) {
				blaze.discard();
			}

			this.ring.clear();
		}
	}

	@Override
	public void startSeenByPlayer(ServerPlayer player) {
		super.startSeenByPlayer(player);
		this.bossBar.addPlayer(player);
	}

	@Override
	public void stopSeenByPlayer(ServerPlayer player) {
		super.stopSeenByPlayer(player);
		this.bossBar.removePlayer(player);
	}

	@Override
	public void setCustomName(Component name) {
		super.setCustomName(name);
		this.bossBar.setName(this.getDisplayName());
	}

	@Override
	public void aiStep() {
		super.aiStep();

		if (this.level().isClientSide()) {
			// Much more smoke and fire than a normal blaze.
			for (int i = 0; i < 3; i++) {
				this.level().addParticle(ParticleTypes.LARGE_SMOKE, this.getRandomX(0.7), this.getRandomY(), this.getRandomZ(0.7), 0.0, 0.05, 0.0);
			}

			this.level().addParticle(ParticleTypes.FLAME, this.getRandomX(0.6), this.getRandomY(), this.getRandomZ(0.6), 0.0, 0.02, 0.0);
		}
	}

	@Override
	public boolean canUsePortal(boolean allowPassengers) {
		return false;
	}

	@Override
	public float getVoicePitch() {
		return 0.4f;
	}

	@Override
	protected float getSoundVolume() {
		return 3.0f;
	}

	@Override
	public AABB getBoundingBoxForCulling() {
		// Keep drawing it while only its ring is on screen.
		return super.getBoundingBoxForCulling().inflate(RING_GAP + 1.0);
	}
}
