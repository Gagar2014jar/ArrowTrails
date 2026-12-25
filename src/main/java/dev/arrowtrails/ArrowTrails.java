package dev.arrowtrails;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

public class ArrowTrails implements ModInitializer {
	private static final int MAX_PER_TICK = 4000;

	private final Map<ServerLevel, List<Segment>> pending = new WeakHashMap<>();

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(TrailPayload.TYPE, TrailPayload.CODEC);

		// catches the last stretch of arrows that vanish on impact
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> record(entity, level));

		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			for (Entity entity : level.getAllEntities()) {
				record(entity, level);
			}

			List<Segment> segments = pending.remove(level);
			if (segments == null) return;

			TrailPayload payload = new TrailPayload(segments);
			for (ServerPlayer player : level.players()) {
				if (ServerPlayNetworking.canSend(player, TrailPayload.TYPE)) {
					ServerPlayNetworking.send(player, payload);
				}
			}
		});
	}

	private void record(Entity entity, ServerLevel level) {
		if (!(entity instanceof AbstractArrow arrow)) return;

		double dx = arrow.getX() - arrow.xo;
		double dy = arrow.getY() - arrow.yo;
		double dz = arrow.getZ() - arrow.zo;
		if (dx * dx + dy * dy + dz * dz < 0.0025) return; // resting

		List<Segment> list = pending.computeIfAbsent(level, k -> new ArrayList<>());
		if (list.size() < MAX_PER_TICK) {
			list.add(new Segment(arrow.xo, arrow.yo, arrow.zo, arrow.getX(), arrow.getY(), arrow.getZ()));
		}
	}
}
