package dev.arrowtrails;

import java.util.ArrayDeque;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.Vec3;

public class ArrowTrailsClient implements ClientModInitializer {
	private static final int LIFETIME = 200;   // ticks (10 s)
	private static final int FADE = 40;        // fade out over the last 2 s
	private static final float WIDTH = 4.0F;
	private static final int COLOR = 0xFF3030;
	private static final int MAX_LINES = 20000;

	private record Line(Vec3 start, Vec3 end, long expires) {}

	private final ArrayDeque<Line> lines = new ArrayDeque<>();
	private final Railgun railgun = new Railgun((start, end) -> lines.add(new Line(start, end, this.now + LIFETIME)));
	private ClientLevel current;
	private long now;

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(TrailPayload.TYPE, (payload, context) -> {
			clearIfLevelChanged(context.client().level);
			for (Segment s : payload.segments()) {
				lines.add(new Line(new Vec3(s.x1(), s.y1(), s.z1()), new Vec3(s.x2(), s.y2(), s.z2()), now + LIFETIME));
			}
			while (lines.size() > MAX_LINES) lines.removeFirst();
		});

		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		ClientTickEvents.END_CLIENT_TICK.register(railgun::tick);
	}

	private void clearIfLevelChanged(ClientLevel level) {
		if (level != current) {
			current = level;
			lines.clear();
		}
	}

	private void tick(Minecraft client) {
		clearIfLevelChanged(client.level);
		now++;
		while (!lines.isEmpty() && lines.peekFirst().expires() <= now) lines.removeFirst();
		if (client.level == null) return;

		try (var ignored = client.collectPerTickGizmos()) {
			for (Line line : lines) {
				int alpha = (int) Math.min(255, (line.expires() - now) * 255 / FADE);
				Gizmos.line(line.start(), line.end(), (alpha << 24) | COLOR, WIDTH);
			}
		}
	}
}
