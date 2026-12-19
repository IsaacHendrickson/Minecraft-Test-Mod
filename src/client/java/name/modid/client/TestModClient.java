package name.modid.client;

import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.entity.EntityRenderers;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;

import name.modid.client.entity.GiantBlazeModel;
import name.modid.client.entity.GiantBlazeRenderer;
import name.modid.client.entity.SandWurmModel;
import name.modid.client.entity.SandWurmRenderer;
import name.modid.entity.ModEntities;

public class TestModClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// This entrypoint is suitable for setting up client-specific logic, such as rendering.
		ModelLayerRegistry.registerModelLayer(SandWurmRenderer.LAYER, SandWurmModel::createLayer);
		EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, ModEntities.SAND_WURM, SandWurmRenderer::new);
		ModelLayerRegistry.registerModelLayer(GiantBlazeRenderer.LAYER, GiantBlazeModel::createLayer);
		EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, ModEntities.GIANT_BLAZE, GiantBlazeRenderer::new);
	}
}
