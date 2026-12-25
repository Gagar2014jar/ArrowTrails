package dev.arrowtrails;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Area selection, test shot recording and prediction. */
public class Railgun {
	private static final double WIND_KNOCKBACK = 1.22;
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("arrowtrails-shot.txt");

	private record Burst(int tick, Vec3 center, double radius) {}

	/** Set by the mixin; null unless a test shot is being recorded. */
	private static Railgun recording;

	private final BiConsumer<Vec3, Vec3> draw;
	private final KeyMapping corner = key("corner", InputConstants.KEY_V);
	private final KeyMapping run = key("run", InputConstants.KEY_K);
	private final KeyMapping reset = key("reset", InputConstants.KEY_J);
	private final List<Burst> bursts = new ArrayList<>();
	private BlockPos a;
	private BlockPos b;
	private int clock;
	private int firstBurst = -1;
	private boolean confirm;

	public Railgun(BiConsumer<Vec3, Vec3> draw) {
		this.draw = draw;
		load();
	}

	private static KeyMapping key(String name, int code) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.arrowtrails." + name,
				InputConstants.Type.KEYBOARD, code, KeyMapping.Category.MISC));
	}

	public static void onExplosion(Vec3 center, double radius) {
		Railgun r = recording;
		if (r == null || !r.area().inflate(4).contains(center)) return;
		if (r.firstBurst < 0) r.firstBurst = r.clock;
		r.bursts.add(new Burst(r.clock - r.firstBurst, center, radius));
	}

	private AABB area() {
		return AABB.encapsulatingFullBlocks(a, b);
	}

	public void tick(Minecraft client) {
		clock++;
		if (client.player == null || client.level == null) {
			recording = null;
			return;
		}
		while (corner.consumeClick()) selectCorner(client);
		while (reset.consumeClick()) {
			recording = null;
			bursts.clear();
			confirm = false;
			save();
			say(client, "Test shot forgotten.");
		}
		while (run.consumeClick()) run(client);

		if (recording == this && firstBurst >= 0 && clock - firstBurst > 40) {
			recording = null;
			save();
			say(client, "Recorded " + bursts.size() + " bursts. Reload, then press K to predict.");
		}
	}

	private void selectCorner(Minecraft client) {
		if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() == HitResult.Type.MISS) {
			say(client, "Look at a block first.");
			return;
		}
		if (a == null || b != null) {
			a = hit.getBlockPos();
			b = null;
			recording = null;
			bursts.clear();
			confirm = false;
			say(client, "Corner 1 set. Look at the opposite corner and press V.");
		} else {
			b = hit.getBlockPos();
			say(client, "Area set. Load the railgun and press K.");
		}
	}

	private void run(Minecraft client) {
		if (a == null || b == null) {
			say(client, "Set two corners with V first.");
			return;
		}
		AABB box = area().inflate(1);
		List<AbstractArrow> arrows = new ArrayList<>();
		int charges = 0;
		for (Entity e : client.level.entitiesForRendering()) {
			if (!box.contains(e.position())) continue;
			if (e instanceof AbstractArrow arrow) arrows.add(arrow);
			else if (e.getType().toString().contains("wind_charge")) charges++;
		}
		if (arrows.isEmpty()) {
			say(client, "No arrows found in the area.");
			return;
		}
		if (bursts.isEmpty()) {
			if (!confirm) {
				confirm = true;
				say(client, "Found " + arrows.size() + " arrows and " + charges
						+ " wind charges. Is this your railgun? Press K again to record a test shot.");
			} else {
				firstBurst = -1;
				recording = this;
				say(client, "Recording. Stay close and fire.");
			}
			return;
		}
		for (AbstractArrow arrow : arrows) simulate(client, arrow);
		say(client, "Predicted " + arrows.size() + " arrows.");
	}

	private void simulate(Minecraft client, AbstractArrow arrow) {
		Vec3 pos = arrow.position();
		Vec3 velocity = arrow.getDeltaMovement();
		if (velocity.lengthSqr() < 0.01) velocity = Vec3.ZERO;
		int last = 0;
		for (Burst burst : bursts) last = Math.max(last, burst.tick());

		for (int t = 0; t < 300; t++) {
			for (Burst burst : bursts) {
				if (burst.tick() != t) continue;
				double distance = pos.distanceTo(burst.center()) / (burst.radius() * 2);
				if (distance > 1 || blocked(client, arrow, pos, burst.center())) continue;
				Vec3 direction = pos.add(0, arrow.getEyeHeight(), 0).subtract(burst.center()).normalize();
				velocity = velocity.add(direction.scale((1 - distance) * WIND_KNOCKBACK));
			}
			if (velocity.lengthSqr() < 0.0001) {
				if (t >= last) return;
				continue;
			}
			Vec3 next = pos.add(velocity);
			BlockHitResult hit = client.level.clip(new ClipContext(pos, next,
					ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow));
			if (hit.getType() != HitResult.Type.MISS) {
				draw.accept(pos, hit.getLocation());
				return;
			}
			draw.accept(pos, next);
			pos = next;
			velocity = velocity.scale(0.99).add(0, -0.05, 0);
		}
	}

	private boolean blocked(Minecraft client, AbstractArrow arrow, Vec3 from, Vec3 to) {
		return client.level.clip(new ClipContext(from, to,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow)).getType() != HitResult.Type.MISS;
	}

	private static void say(Minecraft client, String text) {
		client.player.sendSystemMessage(Component.literal("[Railgun] " + text));
	}

	private void save() {
		List<String> out = new ArrayList<>();
		if (a != null && b != null) {
			out.add(a.getX() + " " + a.getY() + " " + a.getZ() + " " + b.getX() + " " + b.getY() + " " + b.getZ());
			for (Burst s : bursts) {
				out.add(s.tick() + " " + s.center().x + " " + s.center().y + " " + s.center().z + " " + s.radius());
			}
		}
		try {
			Files.write(FILE, out);
		} catch (Exception e) {
			System.err.println("Arrow Trails: could not save shot: " + e);
		}
	}

	private void load() {
		try {
			if (!Files.exists(FILE)) return;
			List<String> in = Files.readAllLines(FILE);
			if (in.isEmpty()) return;
			String[] c = in.get(0).split(" ");
			a = new BlockPos(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]));
			b = new BlockPos(Integer.parseInt(c[3]), Integer.parseInt(c[4]), Integer.parseInt(c[5]));
			for (String line : in.subList(1, in.size())) {
				String[] p = line.split(" ");
				bursts.add(new Burst(Integer.parseInt(p[0]), new Vec3(Double.parseDouble(p[1]),
						Double.parseDouble(p[2]), Double.parseDouble(p[3])), Double.parseDouble(p[4])));
			}
		} catch (Exception e) {
			System.err.println("Arrow Trails: could not load shot: " + e);
		}
	}
}
