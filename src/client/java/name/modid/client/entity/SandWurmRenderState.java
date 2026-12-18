package name.modid.client.entity;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

import name.modid.entity.SandWurm;

public class SandWurmRenderState extends LivingEntityRenderState {
	public SandWurm.State wurmState = SandWurm.State.BURIED;
	/** Ticks spent in the current state, including the part-tick. */
	public float stateTime;
	/** Upward tilt in radians, so it points the way it is jumping. */
	public float tilt;
	/** True while diving after crawling onto the sand, which starts level instead of nose down. */
	public boolean fromCrawl;
}
