package name.modid.entity;

import java.util.function.BiConsumer;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.GameEventTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.PositionSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import name.modid.effect.Burrowing;
import name.modid.item.ModItems;

/**
 * A worm that hides under sand, follows vibrations and leaps out at players.
 *
 * <p>It is always in one of six states:
 * BURIED (hidden and safe from damage), LEAPING (attacking),
 * DIGGING (diving straight back under), SURFACED (crawling over solid ground back to sand),
 * FEEDING (head out, eating meat) and SINKING (pulling its head back under).
 * Once it hears prey it keeps attacking until the prey gets far enough away,
 * unless there is raw meat lying on the sand, which it always goes for first.
 */
public class SandWurm extends Monster {
	public enum State {
		BURIED, LEAPING, SURFACED, DIGGING, FEEDING, SINKING
	}

	// ----- Numbers you can tweak -----
	/** How fast it tunnels, in blocks per tick. Faster than walking, slower than sprinting. */
	private static final double BURROW_SPEED = 0.24;
	/** How far away it can feel vibrations, in blocks. */
	private static final int HEARING_RANGE = 16;
	/** How close (sideways) the player must be before it jumps. */
	private static final double LEAP_RANGE = 4.0;
	/** Once it is hunting something, it gives up when that gets this far away, in blocks. */
	private static final double GIVE_UP_RANGE = 24.0;
	/** How long the dive back into the sand takes, in ticks (20 ticks = 1 second). */
	public static final int DIG_TIME = 10;
	/** How long it waits underground between attacks, in ticks. */
	private static final int LEAP_COOLDOWN = 40;
	/** How fast it crawls over solid ground. 0.7 is about 1 block a second; small changes matter a lot. */
	private static final double CRAWL_SPEED = 0.7;
	/** How far it looks for sand to crawl back to, in blocks. */
	private static final int SAND_SEARCH = 12;
	/** How long it crawls without getting there before it gives up and hops, in ticks. */
	private static final int STUCK_TIME = 400;
	/** How far away it can smell raw meat lying on the sand, in blocks. */
	private static final double MEAT_RANGE = 16.0;
	/** How close (sideways) it comes up to the meat, in blocks. */
	private static final double MOUTH_RANGE = 1.0;
	/** How long one piece of meat keeps it busy, in ticks. */
	public static final int EAT_TIME = 100;
	/** Time between bites while eating, in ticks. */
	public static final int BITE_TIME = 20;
	/** How long its head takes to come up, or to go back under, in ticks. */
	public static final int PEEK_TIME = 8;
	/** How long it hides after being hit while eating, in ticks. */
	private static final int SCARE_TIME = 30;
	/** How long it ignores meat that it cannot reach through the sand, in ticks. */
	private static final int UNREACHABLE_TIME = 100;
	/** Only 1 in this many natural spawn chances succeeds. Bigger means rarer. */
	private static final int SPAWN_RARITY = 80;

	private static final EntityDataAccessor<Integer> STATE =
			SynchedEntityData.defineId(SandWurm.class, EntityDataSerializers.INT);

	private final DynamicGameEventListener<WurmEar> ear = new DynamicGameEventListener<>(new WurmEar());

	private int stateTicks;
	private int leapCooldown;
	private boolean hasBitten;
	private @Nullable ItemEntity meal;
	private int chewTicks;
	private int hideTicks;
	private int ignoreMeatTicks;
	private @Nullable BlockPos sandGoal;
	private State lastState = State.BURIED;
	private boolean divingFromCrawl;

	public SandWurm(EntityType<? extends SandWurm> type, Level level) {
		super(type, level);
	}

	public static AttributeSupplier.Builder createAttributes() {
		// Health and damage match an enderman.
		return Monster.createMonsterAttributes()
				.add(Attributes.MAX_HEALTH, 40.0)
				.add(Attributes.ATTACK_DAMAGE, 7.0)
				.add(Attributes.MOVEMENT_SPEED, BURROW_SPEED)
				.add(Attributes.FOLLOW_RANGE, HEARING_RANGE);
	}

	/** Natural spawning: on open sand, and never close to another sand wurm. */
	public static boolean checkSpawnRules(EntityType<SandWurm> type, ServerLevelAccessor level,
			EntitySpawnReason reason, BlockPos pos, RandomSource random) {
		// It spawns in daylight too, where few other monsters compete, so it needs its own rarity roll.
		return random.nextInt(SPAWN_RARITY) == 0
				&& level.getDifficulty() != Difficulty.PEACEFUL
				&& level.getBlockState(pos.below()).is(BlockTags.SAND)
				&& level.canSeeSky(pos)
				&& level.getEntitiesOfClass(SandWurm.class, new AABB(pos).inflate(64.0)).isEmpty();
	}

	// ----- State -----

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(STATE, State.BURIED.ordinal());
	}

	@Override
	public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
		super.onSyncedDataUpdated(accessor);

		if (STATE.equals(accessor)) {
			State state = this.getState();
			this.divingFromCrawl = state == State.DIGGING && this.lastState == State.SURFACED;
			this.lastState = state;
			this.stateTicks = 0;
		}
	}

	public State getState() {
		return State.values()[this.entityData.get(STATE)];
	}

	private void setState(State state) {
		this.entityData.set(STATE, state.ordinal());
		this.stateTicks = 0;
		this.setNoGravity(state == State.BURIED);
		this.sandGoal = null;

		if (state != State.SURFACED) {
			this.getNavigation().stop();
		}
	}

	/** True for a dive that started by crawling onto the sand, not by landing from a leap. */
	public boolean isDivingFromCrawl() {
		return this.divingFromCrawl;
	}

	public boolean isBuried() {
		return this.getState() == State.BURIED;
	}

	/** Ticks spent in the current state. Used for animations. */
	public int getStateTicks() {
		return this.stateTicks;
	}

	@Override
	public void tick() {
		super.tick();
		this.stateTicks++;
	}

	// ----- Behaviour -----

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);

		if (this.leapCooldown > 0) {
			this.leapCooldown--;
		}

		if (this.ignoreMeatTicks > 0) {
			this.ignoreMeatTicks--;
		}

		// Give up on prey that has died, switched to creative or got too far away.
		LivingEntity prey = this.getTarget();

		if (prey != null && (!this.canHunt(prey) || prey.level() != level
				|| this.distanceToSqr(prey) > GIVE_UP_RANGE * GIVE_UP_RANGE)) {
			this.setTarget(null);
		}

		switch (this.getState()) {
			case BURIED -> this.tickBuried(level);
			case LEAPING -> this.tickLeaping(level);
			case DIGGING -> this.tickDigging(level);
			case SURFACED -> this.tickSurfaced(level);
			case FEEDING -> this.tickFeeding(level);
			case SINKING -> this.tickSinking(level);
		}
	}

	private void tickBuried(ServerLevel level) {
		// No sand underneath (spawned on rock, or someone dug it out): pop up.
		if (!this.isSand(level, this.blockPosition().below())) {
			this.setState(State.SURFACED);
			return;
		}

		this.setNoGravity(true);
		this.setDeltaMovement(Vec3.ZERO);
		this.clearFire();

		if (this.hideTicks > 0) {
			this.hideTicks--;
			return;
		}

		// Food comes before hunting.
		ItemEntity meat = this.ignoreMeatTicks == 0 ? this.findMeat(level, MEAT_RANGE) : null;

		if (meat != null) {
			if (this.isAtMouth(meat, MOUTH_RANGE)) {
				this.startFeeding(meat);
			} else if (!this.burrowTowards(level, meat.position())) {
				this.ignoreMeatTicks = UNREACHABLE_TIME;
			}

			return;
		}

		LivingEntity prey = this.getTarget();

		if (prey == null) {
			return;
		}

		if (this.leapCooldown == 0 && this.isInLeapRange(prey)) {
			this.leapAt(level, prey.position());
		} else {
			// Stay right underneath it, whether or not it is still making noise.
			this.burrowTowards(level, prey.position());
		}
	}

	/** Tunnels one step closer. Returns false if there is no way forward through the sand. */
	private boolean burrowTowards(ServerLevel level, Vec3 target) {
		double dx = target.x - this.getX();
		double dz = target.z - this.getZ();
		double distance = Math.sqrt(dx * dx + dz * dz);

		if (distance < 0.3) {
			return false;
		}

		double step = Math.min(BURROW_SPEED, distance);
		double x = this.getX() + dx / distance * step;
		double z = this.getZ() + dz / distance * step;

		// It can climb or drop one block, but it cannot leave the sand.
		for (int offset : new int[] {0, 1, -1}) {
			BlockPos feet = BlockPos.containing(x, this.getY() + 0.01, z).offset(0, offset, 0);

			if (this.isSand(level, feet.below()) && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) {
				this.face(target);
				this.setPos(x, feet.getY(), z);
				this.spawnSand(level, 6, 0.35);

				if (this.stateTicks % 6 == 0) {
					this.playSound(SoundEvents.SHOVEL_FLATTEN.value(), 0.8f, 0.6f);
				}

				return true;
			}
		}

		return false;
	}

	private void face(Vec3 target) {
		float yaw = (float) (Math.atan2(target.z - this.getZ(), target.x - this.getX()) * 180.0 / Math.PI) - 90.0f;
		this.setYRot(yaw);
		this.setYBodyRot(yaw);
		this.setYHeadRot(yaw);
	}

	private void leapAt(ServerLevel level, Vec3 target) {
		double dx = target.x - this.getX();
		double dz = target.z - this.getZ();

		this.setState(State.LEAPING);
		this.hasBitten = false;
		this.face(target);
		this.setOnGround(false);
		// Dividing by 7.5 lands it on the target or just past it.
		this.setDeltaMovement(dx / 7.5, 0.55, dz / 7.5);
		this.leapCooldown = LEAP_COOLDOWN;
		this.spawnSand(level, 60, 0.8);
		this.playSound(SoundEvents.RAVAGER_ROAR, 1.0f, 1.6f);
	}

	private void tickLeaping(ServerLevel level) {
		if (!this.hasBitten) {
			AABB reach = this.getBoundingBox().inflate(0.4);

			for (LivingEntity prey : level.getEntitiesOfClass(LivingEntity.class, reach, this::canHunt)) {
				this.doHurtTarget(level, prey);
				this.hasBitten = true;
				break;
			}
		}

		if ((this.stateTicks > 5 && this.onGround()) || this.stateTicks > 60 || this.isInWater()) {
			this.spawnSand(level, 30, 0.6);
			BlockPos ground = this.getOnPos();

			// Straight back under if it came down on sand.
			if (this.onGround() && !this.isInWater() && this.isSand(level, ground)) {
				this.startDigging(ground);
			} else {
				this.setState(State.SURFACED);
			}
		}
	}

	private void startDigging(BlockPos ground) {
		// It may have landed on the edge of the sand, so move fully onto that block.
		if (!this.blockPosition().below().equals(ground)) {
			this.setPos(ground.getX() + 0.5, this.getY(), ground.getZ() + 0.5);
		}

		this.setState(State.DIGGING);
		this.playSound(SoundEvents.SHOVEL_FLATTEN.value(), 1.5f, 0.5f);
	}

	private void tickDigging(ServerLevel level) {
		this.setDeltaMovement(0.0, this.getDeltaMovement().y, 0.0);

		// Someone dug the sand out from under it.
		if (!this.isSand(level, this.blockPosition().below())) {
			this.setState(State.SURFACED);
			return;
		}

		this.spawnSand(level, 8, 0.6);

		if (this.stateTicks >= DIG_TIME) {
			this.setState(State.BURIED);
			this.setDeltaMovement(Vec3.ZERO);
			this.leapCooldown = LEAP_COOLDOWN;
		}
	}

	/** Only happens on solid ground: it crawls slowly back to the nearest sand, in plain sight. */
	private void tickSurfaced(ServerLevel level) {
		BlockPos under = this.blockPosition().below();

		if (this.onGround() && this.isSand(level, under)) {
			this.startDigging(under);
			return;
		}

		// Look for sand once a second, after a moment to land.
		if (this.stateTicks % 20 == 5) {
			this.sandGoal = this.findNearestSand(level);
		}

		if (this.sandGoal == null) {
			// No sand anywhere near: it can still lunge at prey that comes close.
			LivingEntity prey = this.getTarget();

			if (this.onGround() && this.leapCooldown == 0 && prey != null && this.isInLeapRange(prey)) {
				this.leapAt(level, prey.position());
			}

			return;
		}

		Vec3 goal = Vec3.atBottomCenterOf(this.sandGoal.above());

		if (this.onGround() && this.stateTicks >= STUCK_TIME && this.stateTicks % 100 == 0) {
			this.leapAt(level, goal);
			return;
		}

		double dx = goal.x - this.getX();
		double dz = goal.z - this.getZ();

		if (dx * dx + dz * dz > 4.0) {
			// Far off: find a way around anything in between.
			if (this.getNavigation().isDone()) {
				this.getNavigation().moveTo(goal.x, goal.y, goal.z, CRAWL_SPEED);
			}
		} else {
			// Close: head straight for the middle of the block, or it stops just short of the sand.
			this.getNavigation().stop();
			this.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, CRAWL_SPEED);
		}

		if (this.stateTicks % 8 == 0) {
			this.spawnSand(level, 3, 0.4);
			this.playSound(SoundEvents.SILVERFISH_STEP, 0.6f, 0.5f);
		}
	}

	/** The closest sand with room above it, within SAND_SEARCH blocks sideways and 3 up or down. */
	private @Nullable BlockPos findNearestSand(ServerLevel level) {
		BlockPos here = this.blockPosition();
		BlockPos best = null;

		for (int x = -SAND_SEARCH; x <= SAND_SEARCH; x++) {
			for (int y = -3; y <= 3; y++) {
				for (int z = -SAND_SEARCH; z <= SAND_SEARCH; z++) {
					BlockPos pos = here.offset(x, y, z);

					if (this.isSand(level, pos) && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
							&& (best == null || pos.distSqr(here) < best.distSqr(here))) {
						best = pos;
					}
				}
			}
		}

		return best;
	}

	// ----- Eating -----

	private void startFeeding(ItemEntity meat) {
		this.meal = meat;
		this.chewTicks = 0;
		this.face(meat.position());
		this.setState(State.FEEDING);
		this.playSound(SoundEvents.SHOVEL_FLATTEN.value(), 1.0f, 0.8f);
	}

	private void tickFeeding(ServerLevel level) {
		this.holdStill();

		// Someone dug the sand out from under it.
		if (!this.isSand(level, this.blockPosition().below())) {
			this.setState(State.SURFACED);
			return;
		}

		// The meat was picked up, pushed away or finished: try for another piece right here.
		if (this.meal == null || !this.isBait(this.meal) || !this.isAtMouth(this.meal, MOUTH_RANGE + 0.8)) {
			this.meal = this.findMeat(level, MOUTH_RANGE + 0.8);

			if (this.meal == null) {
				this.setState(State.SINKING);
				return;
			}

			this.face(this.meal.position());
		}

		if (this.stateTicks < PEEK_TIME) {
			this.spawnSand(level, 8, 0.4);
		}

		if (this.stateTicks % BITE_TIME == BITE_TIME / 2) {
			level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, ItemStackTemplate.fromNonEmptyStack(this.meal.getItem())),
					this.meal.getX(), this.meal.getY() + 0.2, this.meal.getZ(), 8, 0.15, 0.1, 0.15, 0.05);
			this.playSound(SoundEvents.FOX_EAT, 1.0f, 0.6f);
		}

		if (++this.chewTicks >= EAT_TIME) {
			this.chewTicks = 0;
			// Swallow one piece and leave the rest of the stack.
			ItemStack rest = this.meal.getItem().copy();
			rest.shrink(1);

			if (rest.isEmpty()) {
				this.meal.discard();
			} else {
				this.meal.setItem(rest);
			}
		}
	}

	private void tickSinking(ServerLevel level) {
		this.holdStill();
		this.spawnSand(level, 8, 0.4);

		if (this.stateTicks >= PEEK_TIME) {
			this.meal = null;
			this.setState(State.BURIED);
			this.setDeltaMovement(Vec3.ZERO);
			this.leapCooldown = LEAP_COOLDOWN;
		}
	}

	private void holdStill() {
		this.setDeltaMovement(0.0, this.getDeltaMovement().y, 0.0);
	}

	/** The closest raw meat lying on sand within this many blocks. */
	private @Nullable ItemEntity findMeat(ServerLevel level, double range) {
		ItemEntity closest = null;

		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
				this.getBoundingBox().inflate(range, 4.0, range), this::isBait)) {
			if (this.horizontalDistanceSqr(item) <= range * range
					&& (closest == null || this.distanceToSqr(item) < this.distanceToSqr(closest))) {
				closest = item;
			}
		}

		return closest;
	}

	private boolean isBait(ItemEntity item) {
		return item.isAlive() && item.getItem().is(ModItems.WURM_BAIT) && item.onGround()
				&& this.isSand(this.level(), item.getOnPos());
	}

	private boolean isAtMouth(ItemEntity item, double range) {
		return this.horizontalDistanceSqr(item) <= range * range && Math.abs(item.getY() - this.getY()) <= 0.6;
	}

	private boolean isInLeapRange(LivingEntity prey) {
		return this.horizontalDistanceSqr(prey) <= LEAP_RANGE * LEAP_RANGE
				&& Math.abs(prey.getY() - this.getY()) <= 2.5;
	}

	private double horizontalDistanceSqr(Entity other) {
		double dx = other.getX() - this.getX();
		double dz = other.getZ() - this.getZ();
		return dx * dx + dz * dz;
	}

	/** It eats rabbits, and players who are not in creative or spectator mode or burrowed. */
	private boolean canHunt(LivingEntity entity) {
		if (!entity.isAlive() || this.level().getDifficulty() == Difficulty.PEACEFUL) {
			return false;
		}

		if (entity instanceof Player player) {
			return !player.isCreative() && !player.isSpectator() && !Burrowing.isBurrowed(player);
		}

		return entity instanceof Rabbit;
	}

	private boolean isSand(Level level, BlockPos pos) {
		return level.getBlockState(pos).is(BlockTags.SAND);
	}

	private void spawnSand(ServerLevel level, int count, double spread) {
		BlockState ground = level.getBlockState(this.blockPosition().below());

		if (!ground.isAir()) {
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
					this.getX(), this.getY() + 0.1, this.getZ(), count, spread, 0.05, spread, 0.1);
			level.sendParticles(new BlockParticleOption(ParticleTypes.DUST_PILLAR, ground),
					this.getX(), this.getY() + 0.1, this.getZ(), count / 3, spread * 0.5, 0.0, spread * 0.5, 0.05);
		}
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		boolean hurt = super.hurtServer(level, source, amount);

		// Hitting it at its meal makes it duck, so one piece of meat is not a free kill.
		if (hurt && this.isAlive() && this.getState() == State.FEEDING
				&& this.stateTicks >= PEEK_TIME && source.getEntity() != null) {
			this.hideTicks = SCARE_TIME;
			this.setState(State.SINKING);
		}

		return hurt;
	}

	// ----- Being buried means being hidden and untouchable -----

	@Override
	public boolean isInvisible() {
		return this.isBuried() || super.isInvisible();
	}

	@Override
	public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
		return (this.isBuried() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))
				|| super.isInvulnerableTo(level, source);
	}

	@Override
	public boolean isPickable() {
		return !this.isBuried() && super.isPickable();
	}

	@Override
	public boolean isPushable() {
		// It cannot be shoved around while its head is poking out to eat either.
		State state = this.getState();
		return state != State.BURIED && state != State.FEEDING && state != State.SINKING && super.isPushable();
	}

	@Override
	protected void pushEntities() {
		if (!this.isBuried()) {
			super.pushEntities();
		}
	}

	@Override
	public void travel(Vec3 input) {
		// While buried, burrowTowards() moves it instead of normal physics.
		if (!this.isBuried()) {
			super.travel(input);
		}
	}

	@Override
	public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
		return false;
	}

	@Override
	protected Entity.MovementEmission getMovementEmission() {
		// Its own movement makes no footsteps or vibrations.
		return Entity.MovementEmission.NONE;
	}

	// ----- Sounds -----

	@Override
	protected @Nullable SoundEvent getAmbientSound() {
		return this.isBuried() ? null : SoundEvents.SILVERFISH_AMBIENT;
	}

	@Override
	protected SoundEvent getHurtSound(DamageSource source) {
		return SoundEvents.SILVERFISH_HURT;
	}

	@Override
	protected SoundEvent getDeathSound() {
		return SoundEvents.SILVERFISH_DEATH;
	}

	@Override
	public float getVoicePitch() {
		return 0.5f;
	}

	// ----- Feeling vibrations -----

	@Override
	public void updateDynamicGameEventListener(BiConsumer<DynamicGameEventListener<?>, ServerLevel> action) {
		if (this.level() instanceof ServerLevel serverLevel) {
			action.accept(this.ear, serverLevel);
		}
	}

	private class WurmEar implements GameEventListener {
		private final PositionSource position = new EntityPositionSource(SandWurm.this, 0.5f);

		@Override
		public PositionSource getListenerSource() {
			return this.position;
		}

		@Override
		public int getListenerRadius() {
			return HEARING_RANGE;
		}

		@Override
		public boolean handleGameEvent(ServerLevel level, Holder<GameEvent> event, GameEvent.Context context, Vec3 source) {
			if (!event.is(GameEventTags.VIBRATIONS)
					|| !(context.sourceEntity() instanceof LivingEntity maker)
					|| !SandWurm.this.canHunt(maker)) {
				return false;
			}

			// Sneaking and walking on wool stay quiet, just like with sculk sensors.
			if (maker.isSteppingCarefully() && event.is(GameEventTags.IGNORE_VIBRATIONS_SNEAKING)) {
				return false;
			}

			if (context.affectedState() != null && context.affectedState().is(BlockTags.DAMPENS_VIBRATIONS)) {
				return false;
			}

			// Lock on. A player always wins over a rabbit.
			LivingEntity current = SandWurm.this.getTarget();

			if (current == null || (maker instanceof Player && !(current instanceof Player))) {
				SandWurm.this.setTarget(maker);
			}

			return true;
		}
	}
}
