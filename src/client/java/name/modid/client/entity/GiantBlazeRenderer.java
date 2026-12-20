package name.modid.client.entity;

import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import name.modid.TestMod;
import name.modid.entity.GiantBlaze;

public class GiantBlazeRenderer extends MobRenderer<GiantBlaze, LivingEntityRenderState, GiantBlazeModel> {
	public static final ModelLayerLocation LAYER = new ModelLayerLocation(TestMod.id("giant_blaze"), "main");
	private static final Identifier TEXTURE = TestMod.id("textures/entity/giant_blaze.png");

	public GiantBlazeRenderer(EntityRendererProvider.Context context) {
		super(context, new GiantBlazeModel(context.bakeLayer(LAYER)), 1.5f);
	}

	@Override
	public LivingEntityRenderState createRenderState() {
		return new LivingEntityRenderState();
	}

	@Override
	public void extractRenderState(GiantBlaze entity, LivingEntityRenderState state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.scale = GiantBlazeModel.SCALE;
	}

	@Override
	protected int getBlockLightLevel(GiantBlaze entity, BlockPos pos) {
		// Glows in the dark, like a normal blaze.
		return 15;
	}

	@Override
	public Identifier getTextureLocation(LivingEntityRenderState state) {
		return TEXTURE;
	}
}
