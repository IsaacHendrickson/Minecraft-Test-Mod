package name.modid.client.entity;

import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;

import name.modid.TestMod;
import name.modid.entity.SandWurm;

public class SandWurmRenderer extends MobRenderer<SandWurm, SandWurmRenderState, SandWurmModel> {
	public static final ModelLayerLocation LAYER = new ModelLayerLocation(TestMod.id("sand_wurm"), "main");
	private static final Identifier TEXTURE = TestMod.id("textures/entity/sand_wurm.png");

	public SandWurmRenderer(EntityRendererProvider.Context context) {
		super(context, new SandWurmModel(context.bakeLayer(LAYER)), 0.7f);
	}

	@Override
	public SandWurmRenderState createRenderState() {
		return new SandWurmRenderState();
	}

	@Override
	public void extractRenderState(SandWurm wurm, SandWurmRenderState state, float partialTick) {
		super.extractRenderState(wurm, state, partialTick);
		state.wurmState = wurm.getState();
		state.stateTime = wurm.getStateTicks() + partialTick;
		state.tilt = 0.0f;
		state.fromCrawl = wurm.isDivingFromCrawl();

		if (state.wurmState == SandWurm.State.LEAPING) {
			double dx = wurm.getX() - wurm.xOld;
			double dy = wurm.getY() - wurm.yOld;
			double dz = wurm.getZ() - wurm.zOld;
			double across = Math.max(Math.sqrt(dx * dx + dz * dz), 0.15);
			state.tilt = Math.clamp((float) Math.atan2(dy, across), -1.2f, 1.2f);
		}
	}

	@Override
	public Identifier getTextureLocation(SandWurmRenderState state) {
		return TEXTURE;
	}
}
