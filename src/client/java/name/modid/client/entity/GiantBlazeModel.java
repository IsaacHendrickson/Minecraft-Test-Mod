package name.modid.client.entity;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;

/**
 * Just a blaze's head, with no rods: the real blazes circling it take their place.
 * The entity's scale attribute makes it three times this size.
 */
public class GiantBlazeModel extends EntityModel<LivingEntityRenderState> {
	private final ModelPart head;

	public GiantBlazeModel(ModelPart root) {
		super(root);
		this.head = root.getChild("head");
	}

	public static LayerDefinition createLayer() {
		MeshDefinition mesh = new MeshDefinition();
		// y = 24 is the bottom of the hitbox, and the head fills the whole 1-block box.
		mesh.getRoot().addOrReplaceChild("head",
				CubeListBuilder.create().texOffs(0, 0).addBox(-8, -8, -8, 16, 16, 16),
				PartPose.offset(0, 16, 0));
		return LayerDefinition.create(mesh, 64, 32);
	}

	@Override
	public void setupAnim(LivingEntityRenderState state) {
		super.setupAnim(state);
		this.head.yRot = state.yRot * Mth.DEG_TO_RAD;
		this.head.xRot = state.xRot * Mth.DEG_TO_RAD;
		// A slow bob, like a blaze hovering.
		this.head.y += Mth.sin(state.ageInTicks * 0.08f) * 0.6f;
	}
}
