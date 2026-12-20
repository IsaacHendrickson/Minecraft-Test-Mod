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
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;

/**
 * A huge blaze: a head floating on top of a column of smoke, with ordinary blazes
 * circling the smoke in rings of four, the way a blaze's rods circle it.
 *
 * <p>While any blaze is still circling, the boss takes only a fraction of the damage dealt to it,
 * so the fight is about shooting down the rings. It grows a new blaze back every so often.
 * It shoots explosive fireballs like a ghast. Below half health it gets angry: the rings spin
 * faster and get a third ring, it fires bursts of fireballs in every direction,
 * and it hurls blazes from its rings at its target.
 */
public class GiantBlaze extends Blaze {
	// ----- Numbers you can tweak -----
	/** Hitbox size in blocks. The head is the top WIDTH blocks; the rest is the smoky body. */
	public static final float WIDTH = 3.0f;
	public static final float HEIGHT = 6.5f;
	/** How many blazes go in each ring. */
	private static final int PER_RING = 4;
	/** How many blazes circle it at the start: two rings. */
	public static final int RING_SIZE = 8;
	/** How many it can have once it is below half health: three rings. */
	private static final int ANGRY_RING_SIZE = 12;
	/** How much of each hit it takes while shielded by its rings. 0.2 is a fifth. */
	public static final float SHIELDED_DAMAGE = 0.2f;
	/** How far the rings sit from its side, in blocks. */
	private static final double RING_GAP = 2.0;
	/** How long one lap of a ring takes, in ticks (20 ticks = 1 second). */
	private static final int LAP_TIME = 120;
	/** How long one lap takes once it is angry, in ticks. */
	private static final int ANGRY_LAP_TIME = 60;
	/** How long it takes to grow one missing blaze back, in ticks. */
	private static final int REGROW_TIME = 300;
	/** Time between explosive fireballs, in ticks. */
	private static final int BLAST_TIME = 70;
	/** Time between explosive fireballs once it is angry, in ticks. */
	private static final int ANGRY_BLAST_TIME = 45;
	/** How big the explosions are. A ghast's are 1, a creeper's 3. */
	private static final int BLAST_POWER = 2;
	/** Time between fireball bursts once it is angry, in ticks. */
	private static final int BURST_TIME = 160;
	/** How many fireballs each burst has. */
	private static final int BURST_SIZE = 16;
	/** Time between hurling blazes at its target once it is angry, in ticks. */
	private static final int HURL_TIME = 200;

	/** Every blaze in its rings carries this tag, so the rings survive saving and loading. */
	private static final String RING_TAG_PREFIX = "test-mod.giant_blaze_ring.";
	/** Put on the boss once it has made its first rings, so loading it again does not make more. */
	private static final String SUMMONED_TAG = "test-mod.ring_summoned";

	private final ServerBossEvent bossBar = new ServerBossEvent(UUID.randomUUID(), this.getDisplayName(),
			BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
	/** One place per blaze, so a blaze keeps its place on the rings when others die. Empty places are null. */
	private final Blaze[] slots = new Blaze[ANGRY_RING_SIZE];
	private boolean ringLoaded;
	private int regrowTicks;
	private int blastTicks = BLAST_TIME;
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
				.add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
	}

	/** Keeps the boss and its rings from hurting themselves. Called once at startup. */
	public static void initialize() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof GiantBlaze) && !isInAnyRing(entity)) {
				return true;
			}

			// The rings are pinned in place, so they would choke whenever they pass through a hill.
			if (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.CRAMMING)) {
				return false;
			}

			// Its own explosive fireballs blow up next to its rings.
			return !(source.getEntity() instanceof GiantBlaze);
		});
	}

	private static boolean isInAnyRing(Entity entity) {
		if (!(entity instanceof Blaze)) {
			return false;
		}

		for (String tag : entity.entityTags()) {
			if (tag.startsWith(RING_TAG_PREFIX)) {
				return true;
			}
		}

		return false;
	}

	public boolean isAngry() {
		return this.getHealth() <= this.getMaxHealth() / 2.0f;
	}

	/** The blazes circling it right now. Only filled in on the server. */
	public List<Blaze> getRing() {
		List<Blaze> ring = new ArrayList<>();

		for (Blaze blaze : this.slots) {
			if (blaze != null) {
				ring.add(blaze);
			}
		}

		return ring;
	}

	private boolean hasRing() {
		for (Blaze blaze : this.slots) {
			if (blaze != null) {
				return true;
			}
		}

		return false;
	}

	private String ringTag() {
		return RING_TAG_PREFIX + this.getUUID();
	}

	// ----- The rings -----

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);

		if (!this.ringLoaded) {
			this.loadRing(level);
		}

		for (int i = 0; i < this.slots.length; i++) {
			if (this.slots[i] != null && (!this.slots[i].isAlive() || this.slots[i].level() != level)) {
				this.slots[i] = null;
			}
		}

		if (++this.regrowTicks >= REGROW_TIME) {
			this.regrowTicks = 0;
			int free = this.freeSlot();

			if (free >= 0) {
				this.addToRing(level, free);
			}
		}

		this.moveRing();
		LivingEntity target = this.getTarget();

		if (target != null && target.isAlive()) {
			if (--this.blastTicks <= 0 && this.hasLineOfSight(target)) {
				this.blastTicks = this.isAngry() ? ANGRY_BLAST_TIME : BLAST_TIME;
				this.shootBlast(level, target);
			}

			if (this.isAngry()) {
				if (--this.burstTicks <= 0) {
					this.burstTicks = BURST_TIME;
					this.fireBurst(level);
				}

				if (--this.hurlTicks <= 0 && this.hasRing()) {
					this.hurlTicks = HURL_TIME;
					this.hurl(level, target);
				}
			}
		}

		this.bossBar.setProgress(this.getHealth() / this.getMaxHealth());
		this.bossBar.setColor(this.isAngry() ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
	}

	/** The first empty place it is allowed to fill right now, or -1. */
	private int freeSlot() {
		int max = this.isAngry() ? ANGRY_RING_SIZE : RING_SIZE;

		for (int i = 0; i < max; i++) {
			if (this.slots[i] == null) {
				return i;
			}
		}

		return -1;
	}

	/** Finds its rings again after loading, or makes the first ones. */
	private void loadRing(ServerLevel level) {
		this.ringLoaded = true;
		String tag = this.ringTag();

		for (Blaze blaze : level.getEntitiesOfClass(Blaze.class, this.getBoundingBox().inflate(16.0),
				blaze -> blaze != this && blaze.entityTags().contains(tag))) {
			int free = this.freeSlot();

			if (free < 0) {
				break;
			}

			this.slots[free] = blaze;
		}

		if (!this.entityTags().contains(SUMMONED_TAG)) {
			this.addTag(SUMMONED_TAG);

			for (int free = this.freeSlot(); free >= 0; free = this.freeSlot()) {
				this.addToRing(level, free);
			}
		}
	}

	private void addToRing(ServerLevel level, int slot) {
		Blaze blaze = EntityTypes.BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED);

		if (blaze == null) {
			return;
		}

		Vec3 place = this.slotPosition(slot, blaze);
		blaze.snapTo(place.x, place.y, place.z, this.getYRot(), 0.0f);
		blaze.addTag(this.ringTag());
		blaze.setPersistenceRequired();
		blaze.setNoGravity(true);
		level.addFreshEntity(blaze);
		this.slots[slot] = blaze;

		level.sendParticles(ParticleTypes.FLAME, place.x, place.y + 0.9, place.z, 30, 0.5, 0.5, 0.5, 0.1);
		this.playSound(SoundEvents.BLAZE_SHOOT, 2.0f, 0.5f);
	}

	/**
	 * Where a blaze's feet go. Like a blaze's rods: rings of four around the body,
	 * the top ring just under the head, and each ring spinning the other way from the one above.
	 */
	private Vec3 slotPosition(int slot, Blaze blaze) {
		int ring = slot / PER_RING;
		int lap = this.isAngry() ? ANGRY_LAP_TIME : LAP_TIME;
		float spin = (this.tickCount % lap) * Mth.TWO_PI / lap;
		// Each ring is turned an eighth of a lap from the one above, so they don't line up.
		float angle = (ring % 2 == 0 ? spin : -spin) + (slot % PER_RING) * Mth.TWO_PI / PER_RING + ring * Mth.PI / PER_RING;
		double radius = WIDTH * 0.5 + RING_GAP - ring * 0.3;
		// Blaze rods bob up and down; so do these.
		double bob = Mth.sin(this.tickCount * 0.1f + slot * 1.7f) * 0.3;
		double middle = this.getY() + HEIGHT - WIDTH - 0.6 - ring * 1.6 + bob;
		return new Vec3(this.getX() + Mth.cos(angle) * radius, middle - blaze.getBbHeight() * 0.5, this.getZ() + Mth.sin(angle) * radius);
	}

	private void moveRing() {
		for (int i = 0; i < this.slots.length; i++) {
			Blaze blaze = this.slots[i];

			if (blaze != null) {
				Vec3 place = this.slotPosition(i, blaze);
				blaze.setPos(place.x, place.y, place.z);
				blaze.setDeltaMovement(Vec3.ZERO);
				blaze.fallDistance = 0.0;
			}
		}
	}

	/** Where the middle of its head is. Fireballs come out of here. */
	private Vec3 headCenter() {
		return this.position().add(0.0, HEIGHT - WIDTH * 0.5, 0.0);
	}

	/** Shoots an explosive fireball at the target, like a ghast. */
	private void shootBlast(ServerLevel level, LivingEntity target) {
		Vec3 head = this.headCenter();
		Vec3 direction = target.getEyePosition().subtract(head).normalize();
		LargeFireball fireball = new LargeFireball(level, this, direction, BLAST_POWER);
		// Start it outside the head so it doesn't hit the boss itself.
		Vec3 start = head.add(direction.scale(WIDTH * 0.5 + 1.0));
		fireball.setPos(start.x, start.y, start.z);
		level.addFreshEntity(fireball);
		this.playSound(SoundEvents.GHAST_SHOOT, 3.0f, 0.6f);
	}

	/** Fires a flat ring of fireballs outwards in every direction. */
	private void fireBurst(ServerLevel level) {
		Vec3 head = this.headCenter();
		this.playSound(SoundEvents.BLAZE_SHOOT, 3.0f, 0.6f);

		for (int i = 0; i < BURST_SIZE; i++) {
			float angle = i * Mth.TWO_PI / BURST_SIZE;
			Vec3 direction = new Vec3(Mth.cos(angle), -0.15, Mth.sin(angle));
			SmallFireball fireball = new SmallFireball(level, this, direction);
			double out = WIDTH * 0.5 + 0.5;
			fireball.setPos(head.x + direction.x * out, head.y, head.z + direction.z * out);
			level.addFreshEntity(fireball);
		}
	}

	/** Lets go of the blaze closest to the target and throws it straight at it. */
	private void hurl(ServerLevel level, LivingEntity target) {
		int closest = -1;

		for (int i = 0; i < this.slots.length; i++) {
			if (this.slots[i] != null && (closest < 0 || this.slots[i].distanceToSqr(target) < this.slots[closest].distanceToSqr(target))) {
				closest = i;
			}
		}

		Blaze blaze = this.slots[closest];
		this.release(closest);
		blaze.setTarget(target);
		blaze.setDeltaMovement(target.getEyePosition().subtract(blaze.position()).normalize().scale(1.2));
		blaze.igniteForSeconds(5.0f);
		level.sendParticles(ParticleTypes.FLAME, blaze.getX(), blaze.getY(0.5), blaze.getZ(), 20, 0.3, 0.3, 0.3, 0.05);
		this.playSound(SoundEvents.BLAZE_AMBIENT, 3.0f, 0.5f);
	}

	/** Lets a blaze leave the rings and act like any other blaze. */
	private void release(int slot) {
		Blaze blaze = this.slots[slot];
		this.slots[slot] = null;
		blaze.removeTag(this.ringTag());
		blaze.setNoGravity(false);
	}

	// ----- Shield, death and the boss bar -----

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		boolean shielded = this.hasRing() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);

		if (shielded && source.getEntity() != null) {
			Vec3 head = this.headCenter();
			level.sendParticles(ParticleTypes.ENCHANTED_HIT, head.x, head.y, head.z, 20, 1.0, 1.0, 1.0, 0.2);
		}

		return super.hurtServer(level, source, shielded ? amount * SHIELDED_DAMAGE : amount);
	}

	@Override
	public void die(DamageSource source) {
		super.die(source);

		// With the boss gone, its rings fly off as ordinary blazes.
		for (int i = 0; i < this.slots.length; i++) {
			if (this.slots[i] != null) {
				this.release(i);
			}
		}
	}

	@Override
	public void remove(RemovalReason reason) {
		super.remove(reason);

		// Despawned on peaceful: take the rings with it.
		if (reason == RemovalReason.KILLED || reason == RemovalReason.DISCARDED) {
			for (int i = 0; i < this.slots.length; i++) {
				if (this.slots[i] != null) {
					this.slots[i].discard();
					this.slots[i] = null;
				}
			}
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
			// The body is a thick column of smoke under the head, with embers in it.
			double bodyTop = HEIGHT - WIDTH;

			for (int i = 0; i < 6; i++) {
				this.level().addParticle(ParticleTypes.LARGE_SMOKE,
						this.getX() + (this.random.nextDouble() - 0.5) * WIDTH * 0.6,
						this.getY() + this.random.nextDouble() * bodyTop,
						this.getZ() + (this.random.nextDouble() - 0.5) * WIDTH * 0.6,
						0.0, 0.03, 0.0);
			}

			if (this.random.nextInt(2) == 0) {
				this.level().addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
						this.getX() + (this.random.nextDouble() - 0.5) * WIDTH * 0.4,
						this.getY() + this.random.nextDouble() * bodyTop,
						this.getZ() + (this.random.nextDouble() - 0.5) * WIDTH * 0.4,
						0.0, 0.01, 0.0);
			}

			this.level().addParticle(ParticleTypes.FLAME,
					this.getX() + (this.random.nextDouble() - 0.5) * WIDTH * 0.5,
					this.getY() + this.random.nextDouble() * bodyTop,
					this.getZ() + (this.random.nextDouble() - 0.5) * WIDTH * 0.5,
					0.0, 0.02, 0.0);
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
}
