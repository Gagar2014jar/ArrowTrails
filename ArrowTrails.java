package dev.arrowtrails;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

public class ArrowTrails implements ModInitializer {
	@Override
	public void onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(TrailPayload.TYPE, TrailPayload.CODEC);
	}
}
