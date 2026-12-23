package dev.arrowtrails;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

public class ArrowTrails implements ClientModInitializer {
	private static final int LIFETIME = 200;      // ticks (10 s)
	private static final int REDRAW = 5;          // ticks between redraws
	private static final double SPACING = 1.0;    // blocks between dots
	private static final int MAX_POINTS = 6000;   // oldest dots are dropped first
	private static final DustParticleOptions DOT = new DustParticleOptions(0xFF2020, 1.0F);

	private record Point(Vec3 pos, long expires) {}

	private final ArrayDeque<Point> points = new ArrayDeque<>();
	private final Map<AbstractArrow, Integer> lastAge = new WeakHashMap<>();

	private ClientLevel current;
	private long now;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_LEVEL_TICK.register(this::tick);
	}

	private void tick(ClientLevel level) {
		if (level != current) { // joined a server or changed dimension
			current = level;
			points.clear();
			lastAge.clear();
		}
		now++;

		for (Entity entity : level.entitiesForRendering()) {
			if (!(entity instanceof AbstractArrow arrow)) continue;
			Integer previous = lastAge.put(arrow, arrow.tickCount);
			if (previous != null && previous == arrow.tickCount) continue; // not ticking

			Vec3 from = new Vec3(arrow.xo, arrow.yo, arrow.zo);
			Vec3 path = arrow.position().subtract(from);
			double length = path.length();
			if (length < 0.05) continue; // stuck or resting

			int steps = Math.min((int) Math.ceil(length / SPACING), MAX_POINTS);
			for (int i = 0; i <= steps; i++) {
				points.add(new Point(from.add(path.scale((double) i / steps)), now + LIFETIME));
			}
		}

		while (!points.isEmpty() && (points.peekFirst().expires() <= now || points.size() > MAX_POINTS)) {
			points.removeFirst();
		}

		if (now % REDRAW != 0) return;
		for (Point p : points) {
			level.addParticle(DOT, true, true, p.pos().x, p.pos().y, p.pos().z, 0, 0, 0);
		}
	}
}
