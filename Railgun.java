package dev.arrowtrails;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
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

	private static final Path SAVES = FabricLoader.getInstance().getConfigDir().resolve("arrowtrails-railguns");

	private record Flight(List<Path3> path, Vec3 end, int tick, double speed, boolean onTarget) {}

	private record Impact(Vec3 pos, double speed, boolean onTarget) {}

	private final List<Impact> impacts = new ArrayList<>();
	private final KeyMapping aim = key("target", InputConstants.KEY_T);
	private UUID targetPlayer;
	private Vec3 targetSpot;
	private String targetName = "";
	/** Quarter turns applied to a saved railgun when it is loaded. */
	private int turn;

	/** Why arrows did or did not get pushed in the last prediction. */
	private int pushed;
	private int behindBlocks;

	private record Burst(int tick, Vec3 center, double radius) {}

	private static final Path TOOL_FILE = FabricLoader.getInstance().getConfigDir().resolve("arrowtrails-tool.txt");

	/** Set by the mixin; null unless a test shot is being recorded. */
	private static Railgun recording;

	private record Path3(Vec3 start, Vec3 end) {}

	/** Predicted lines; they stay until K is pressed again. */
	private final List<Path3> predicted = new ArrayList<>();
	private ClientLevel shownIn;
	private final KeyMapping menu = key("menu", InputConstants.KEY_M);
	private final KeyMapping run = key("run", InputConstants.KEY_K);
	private String tool = "minecraft:stick";
	private String status = "";
	private boolean showArea = true;
	/** Wind charges loaded during the test shot; 0 if unknown. */
	private int shotCharges;
	/** Name of the saved railgun in use, or empty. */
	private String loaded = "";
	private BlockPos a;
	private BlockPos b;
	private final List<Burst> bursts = new ArrayList<>();
	private int clock;
	private int firstBurst = -1;

	public Railgun() {
		load();
		try {
			if (Files.exists(TOOL_FILE)) tool = Files.readString(TOOL_FILE).trim();
		} catch (Exception e) {
			System.err.println("Arrow Trails: could not load tool: " + e);
		}
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			if (!level.isClientSide() || !isTool(player.getMainHandItem())) return InteractionResult.PASS;
			setCorner(true, pos.immutable());
			return InteractionResult.FAIL; // do not break the block
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !isTool(player.getMainHandItem())) {
				return InteractionResult.PASS;
			}
			setCorner(false, hit.getBlockPos().immutable());
			return InteractionResult.FAIL; // do not use the block
		});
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
		if (client.level != shownIn) {
			shownIn = client.level;
			clearShown();
		}
		while (menu.consumeClick()) client.gui.setScreen(new RailgunMenu(this));
		while (aim.consumeClick()) pickTarget(client);
		while (run.consumeClick()) {
			if (predicted.isEmpty()) predict(client);
			else clearShown();
		}

		try (var ignored = client.collectPerTickGizmos()) {
			for (Path3 p : predicted) Gizmos.line(p.start(), p.end(), 0xFFFF3030, 4.0F);
			drawImpacts();
			AABB target = targetBox(client);
			if (target != null) Gizmos.cuboid(target, GizmoStyle.stroke(0xFFFF55FF, 2.0F));
			if (showArea) {
				if (a != null) Gizmos.cuboid(new AABB(a).inflate(0.01), GizmoStyle.stroke(0xFFFF5555, 2.0F));
				if (b != null) Gizmos.cuboid(new AABB(b).inflate(0.01), GizmoStyle.stroke(0xFF5555FF, 2.0F));
				if (a != null && b != null) Gizmos.cuboid(area(), GizmoStyle.stroke(0xFFFFFFFF, 2.0F));
			}
		}

		if (recording == this && firstBurst >= 0 && clock - firstBurst > 40) {
			recording = null;
			save();
			say(client, "Recorded " + bursts.size() + " bursts. Reload, then press K to predict.");
		}
	}

	private boolean isTool(ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(tool);
	}

	private void setCorner(boolean first, BlockPos pos) {
		if (pos.equals(first ? a : b)) return;
		loaded = "";
		if (first) a = pos;
		else b = pos;
		recording = null;
		bursts.clear();
		clearShown();
		save();
		say(Minecraft.getInstance(), (first ? "Corner 1: " : "Corner 2: ") + pos.toShortString());
	}

	private List<AbstractArrow> arrowsInArea(Minecraft client) {
		List<AbstractArrow> arrows = new ArrayList<>();
		AABB box = area().inflate(1);
		for (Entity e : client.level.entitiesForRendering()) {
			if (e instanceof AbstractArrow arrow && box.contains(e.position())) arrows.add(arrow);
		}
		return arrows;
	}

	private int chargesInArea(Minecraft client) {
		int charges = 0;
		AABB box = area().inflate(1);
		for (Entity e : client.level.entitiesForRendering()) {
			if (box.contains(e.position()) && e.getType().toString().contains("wind_charge")) charges++;
		}
		return charges;
	}

	private boolean ready(Minecraft client) {
		if (a == null || b == null) {
			say(client, "Select both corners with your tool first.");
			return false;
		}
		if (arrowsInArea(client).isEmpty()) {
			say(client, "No arrows found in the area.");
			return false;
		}
		return true;
	}

	void record(Minecraft client) {
		if (!ready(client)) return;
		bursts.clear();
		clearShown();
		firstBurst = -1;
		loaded = "";
		shotCharges = chargesInArea(client);
		recording = this;
		say(client, "Recording " + arrowsInArea(client).size() + " arrows and " + shotCharges
				+ " wind charges. Stay close and fire.");
	}

	private void predict(Minecraft client) {
		if (!ready(client)) return;
		if (bursts.isEmpty() || recording == this) {
			say(client, "Record a test shot or load a saved railgun in the menu (M).");
			return;
		}
		List<AbstractArrow> arrows = arrowsInArea(client);
		int charges = chargesInArea(client);
		double strength = shotCharges > 0 && charges > 0 ? (double) charges / shotCharges : 1;
		clearShown();
		AABB target = targetBox(client);
		int onTarget = 0;
		int moving = 0;
		int blockedOnly = 0;
		for (AbstractArrow arrow : arrows) {
			pushed = 0;
			behindBlocks = 0;
			Flight flight = simulate(client, arrow, strength, target);
			if (pushed > 0) moving++;
			else if (behindBlocks > 0) blockedOnly++;
			predicted.addAll(flight.path());
			if (flight.end() != null) impacts.add(new Impact(flight.end(), flight.speed(), flight.onTarget()));
			if (flight.onTarget()) onTarget++;
		}
		String hits = target == null ? "" : " " + onTarget + " hit " + targetName + ".";
		say(client, "Predicted " + arrows.size() + " arrows with " + charges + " wind charges." + hits);
		say(client, "Pushed: " + moving + ", blocked: " + blockedOnly + ", out of reach: "
				+ (arrows.size() - moving - blockedOnly) + ", bursts: " + bursts.size());
	}

	private void clearShown() {
		predicted.clear();
		impacts.clear();
	}

	/** One marker and speed label per block that gets hit. */
	private void drawImpacts() {
		List<BlockPos> done = new ArrayList<>();
		for (Impact impact : impacts) {
			BlockPos cell = BlockPos.containing(impact.pos());
			if (done.contains(cell)) continue;
			done.add(cell);
			int count = 0;
			double fastest = 0;
			for (Impact other : impacts) {
				if (!BlockPos.containing(other.pos()).equals(cell)) continue;
				count++;
				fastest = Math.max(fastest, other.speed());
			}
			int color = impact.onTarget() ? 0xFFFF55FF : 0xFFFFFF55;
			Gizmos.cuboid(AABB.ofSize(impact.pos(), 0.3, 0.3, 0.3), GizmoStyle.stroke(color, 3.0F));
			Gizmos.billboardText(count + "x " + Math.round(fastest) + " b/t", impact.pos().add(0, 0.6, 0),
					TextGizmo.Style.whiteAndCentered());
		}
	}

	/** Selects the player you look at, or a stand-in on the block you look at. */
	private void pickTarget(Minecraft client) {
		Vec3 eye = client.player.getEyePosition();
		Vec3 end = eye.add(client.player.getViewVector(1.0F).scale(300));
		BlockHitResult block = client.level.clip(new ClipContext(eye, end,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player));
		double nearest = block.getType() == HitResult.Type.MISS ? Double.MAX_VALUE
				: eye.distanceToSqr(block.getLocation());
		Player found = null;
		for (Player other : client.level.players()) {
			if (other == client.player) continue;
			Optional<Vec3> hit = other.getBoundingBox().inflate(0.3).clip(eye, end);
			if (hit.isPresent() && eye.distanceToSqr(hit.get()) < nearest) {
				nearest = eye.distanceToSqr(hit.get());
				found = other;
			}
		}
		clearShown();
		targetPlayer = null;
		targetSpot = null;
		if (found != null) {
			targetPlayer = found.getUUID();
			targetName = found.getName().getString();
			say(client, "Target: " + targetName);
		} else if (block.getType() != HitResult.Type.MISS) {
			BlockPos pos = block.getBlockPos();
			targetSpot = new Vec3(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
			targetName = "the test spot";
			say(client, "Target: a player standing on that block.");
		} else {
			say(client, "Target cleared.");
		}
	}

	AABB targetBox(Minecraft client) {
		if (targetSpot != null) return AABB.ofSize(targetSpot.add(0, 0.9, 0), 0.6, 1.8, 0.6);
		if (targetPlayer == null || client.level == null) return null;
		Player player = client.level.getPlayerByUUID(targetPlayer);
		return player == null ? null : player.getBoundingBox();
	}

	/** Blocks from the loaded arrows to the target, or -1. */
	int targetDistance(Minecraft client) {
		AABB target = targetBox(client);
		if (target == null || !hasArea()) return -1;
		return (int) Math.round(area().getCenter().distanceTo(target.getCenter()));
	}

	String targetName() {
		return targetName;
	}

	/** Each arrow that would hit the target, as {tick, damage}. */
	List<int[]> targetHits(Minecraft client, double strength) {
		List<int[]> hits = new ArrayList<>();
		AABB target = targetBox(client);
		if (target == null) return hits;
		for (AbstractArrow arrow : arrowsInArea(client)) {
			Flight flight = simulate(client, arrow, strength, target);
			if (flight.onTarget()) hits.add(new int[] {flight.tick(), (int) Math.ceil(flight.speed() * 2)});
		}
		return hits;
	}

	int arrowCount(Minecraft client) {
		return hasArea() ? arrowsInArea(client).size() : 0;
	}

	void forget(Minecraft client) {
		recording = null;
		bursts.clear();
		clearShown();
		shotCharges = 0;
		loaded = "";
		save();
		say(client, "Test shot forgotten.");
	}

	void clearArea(Minecraft client) {
		forget(client);
		a = null;
		b = null;
		save();
		say(client, "Area cleared.");
	}

	void useHeldAsTool(Minecraft client) {
		ItemStack held = client.player.getMainHandItem();
		if (held.isEmpty()) {
			say(client, "Hold the item you want to use first.");
			return;
		}
		tool = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
		try {
			Files.writeString(TOOL_FILE, tool);
		} catch (Exception e) {
			System.err.println("Arrow Trails: could not save tool: " + e);
		}
		say(client, "Selection tool: " + tool);
	}

	void toggleArea() {
		showArea = !showArea;
	}

	boolean showsArea() {
		return showArea;
	}

	String status() {
		return status;
	}

	String toolLine() {
		return "Tool: " + tool.replace("minecraft:", "") + "  (left / right click)";
	}

	String areaLine() {
		if (a == null || b == null) return "Area: not selected";
		return "Area: " + (Math.abs(a.getX() - b.getX()) + 1) + " x " + (Math.abs(a.getY() - b.getY()) + 1)
				+ " x " + (Math.abs(a.getZ() - b.getZ()) + 1);
	}

	String shotLine() {
		if (recording == this) return "Test shot: recording...";
		if (bursts.isEmpty()) return "Test shot: none";
		return "Test shot: " + bursts.size() + " bursts, " + shotCharges + " charges";
	}

	private Flight simulate(Minecraft client, AbstractArrow arrow, double strength, AABB target) {
		List<Path3> path = new ArrayList<>();
		Vec3 pos = arrow.position();
		Vec3 velocity = arrow.getDeltaMovement();
		if (velocity.lengthSqr() < 0.01) velocity = Vec3.ZERO;
		int last = 0;
		for (Burst burst : bursts) last = Math.max(last, burst.tick());

		for (int t = 0; t < 300; t++) {
			for (Burst burst : bursts) {
				if (burst.tick() != t) continue;
				double distance = pos.distanceTo(burst.center()) / (burst.radius() * 2);
				if (distance > 1) continue;
				if (blocked(client, arrow, pos, burst.center())) {
					behindBlocks++;
					continue;
				}
				pushed++;
				Vec3 direction = pos.add(0, arrow.getEyeHeight(), 0).subtract(burst.center()).normalize();
				velocity = velocity.add(direction.scale((1 - distance) * (burst.radius() < 2 ? WIND_KNOCKBACK : 1.0) * strength));
			}
			if (velocity.lengthSqr() < 0.0001) {
				if (t >= last) break;
				continue;
			}
			Vec3 next = pos.add(velocity);
			BlockHitResult hit = client.level.clip(new ClipContext(pos, next,
					ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow));
			Vec3 stop = hit.getType() == HitResult.Type.MISS ? next : hit.getLocation();
			if (target != null) {
				Optional<Vec3> struck = target.inflate(0.3).clip(pos, stop);
				if (struck.isPresent()) {
					path.add(new Path3(pos, struck.get()));
					return new Flight(path, struck.get(), t, velocity.length(), true);
				}
			}
			path.add(new Path3(pos, stop));
			if (hit.getType() != HitResult.Type.MISS) {
				return new Flight(path, stop, t, velocity.length(), false);
			}
			pos = next;
			velocity = velocity.scale(0.99).add(0, -0.05, 0);
		}
		return new Flight(path, null, 0, 0, false);
	}

	private boolean blocked(Minecraft client, AbstractArrow arrow, Vec3 from, Vec3 to) {
		return client.level.clip(new ClipContext(from, to,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow)).getType() != HitResult.Type.MISS;
	}

	private BlockPos origin() {
		return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
	}

	List<String> savedNames() {
		List<String> names = new ArrayList<>();
		try {
			if (!Files.isDirectory(SAVES)) return names;
			try (var files = Files.list(SAVES)) {
				files.map(f -> f.getFileName().toString())
						.filter(f -> f.endsWith(".txt"))
						.forEach(f -> names.add(f.substring(0, f.length() - 4)));
			}
		} catch (Exception e) {
			System.err.println("Arrow Trails: could not list saves: " + e);
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	private static String clean(String name) {
		return name.replaceAll("[^\\p{L}\\p{N} _-]", "").trim();
	}

	private static Path profile(String name) {
		return SAVES.resolve(name + ".txt");
	}

	/** Saves the test shot relative to the area, so it works on a copy elsewhere. */
	void saveProfile(Minecraft client, String typed) {
		if (a == null || b == null || bursts.isEmpty() || recording == this) {
			say(client, "Record a test shot first.");
			return;
		}
		String name = clean(typed);
		if (name.isEmpty()) {
			say(client, "Type a name first.");
			return;
		}
		if (Files.exists(profile(name))) {
			say(client, "That name is already used.");
			return;
		}
		BlockPos o = origin();
		List<String> out = new ArrayList<>();
		out.add(Integer.toString(shotCharges));
		for (Burst s : bursts) {
			out.add(s.tick() + " " + (s.center().x - o.getX()) + " " + (s.center().y - o.getY()) + " "
					+ (s.center().z - o.getZ()) + " " + s.radius());
		}
		try {
			Files.createDirectories(SAVES);
			Files.write(profile(name), out);
			loaded = name;
			say(client, "Saved " + name + ".");
		} catch (Exception e) {
			say(client, "Could not save: " + e);
		}
	}

	void loadProfile(Minecraft client, String name) {
		if (a == null || b == null) {
			say(client, "Select the railgun's area first.");
			return;
		}
		try {
			List<String> in = Files.readAllLines(profile(name));
			BlockPos o = origin();
			List<Burst> read = new ArrayList<>();
			for (String line : in.subList(1, in.size())) {
				String[] p = line.split(" ");
				double x = Double.parseDouble(p[1]);
				double z = Double.parseDouble(p[3]);
				// size of the area selected now, which is the turned copy
				double width = Math.abs(a.getX() - b.getX()) + 1;
				double depth = Math.abs(a.getZ() - b.getZ()) + 1;
				double turnedX = turn == 1 ? width - z : turn == 2 ? width - x : turn == 3 ? z : x;
				double turnedZ = turn == 1 ? x : turn == 2 ? depth - z : turn == 3 ? depth - x : z;
				read.add(new Burst(Integer.parseInt(p[0]), new Vec3(o.getX() + turnedX,
						o.getY() + Double.parseDouble(p[2]), o.getZ() + turnedZ), Double.parseDouble(p[4])));
			}
			shotCharges = Integer.parseInt(in.get(0));
			recording = null;
			clearShown();
			bursts.clear();
			bursts.addAll(read);
			loaded = name;
			save();
			say(client, "Loaded " + name + ".");
		} catch (Exception e) {
			say(client, "Could not load " + name + ": " + e);
		}
	}

	void renameProfile(Minecraft client, String old, String typed) {
		String name = clean(typed);
		if (name.isEmpty()) {
			say(client, "Type the new name in the box first.");
			return;
		}
		try {
			Files.move(profile(old), profile(name));
			if (loaded.equals(old)) loaded = name;
			say(client, "Renamed to " + name + ".");
		} catch (Exception e) {
			say(client, "Could not rename. Is the name already used?");
		}
	}

	void deleteProfile(Minecraft client, String name) {
		try {
			Files.delete(profile(name));
			if (loaded.equals(name)) loaded = "";
			say(client, "Deleted " + name + ".");
		} catch (Exception e) {
			say(client, "Could not delete: " + e);
		}
	}

	/** Speed of each arrow right after the recorded bursts. */
	List<Double> launchSpeeds(Minecraft client) {
		List<Double> speeds = new ArrayList<>();
		if (!hasArea() || !hasShot()) return speeds;
		int last = 0;
		for (Burst burst : bursts) last = Math.max(last, burst.tick());
		for (AbstractArrow arrow : arrowsInArea(client)) {
			Vec3 pos = arrow.position();
			Vec3 velocity = Vec3.ZERO;
			for (int t = 0; t <= last; t++) {
				for (Burst burst : bursts) {
					if (burst.tick() != t) continue;
					double distance = pos.distanceTo(burst.center()) / (burst.radius() * 2);
					if (distance > 1) continue;
					Vec3 direction = pos.add(0, arrow.getEyeHeight(), 0).subtract(burst.center()).normalize();
					velocity = velocity.add(direction.scale((1 - distance) * (burst.radius() < 2 ? WIND_KNOCKBACK : 1.0)));
				}
				if (t == last) break;
				pos = pos.add(velocity);
				velocity = velocity.scale(0.99).add(0, -0.05, 0);
			}
			if (velocity.length() > 0.1) speeds.add(velocity.length());
		}
		return speeds;
	}

	int shotCharges() {
		return shotCharges;
	}

	void setShotCharges(int count) {
		shotCharges = count;
		save();
	}

	String type() {
		if (bursts.isEmpty()) return "unknown";
		return bursts.get(0).radius() < 2 ? "wind charges" : "TNT / carts";
	}

	/** Puts a prefilled GitHub issue link on the clipboard. */
	void copyFeedbackLink(Minecraft client) {
		String body = "What happened:\n\nWhat I expected:\n\nSetup: type " + type() + ", charges " + shotCharges
				+ ", bursts " + bursts.size() + ", " + areaLine();
		String link = "https://github.com/Gagar2014jar/ArrowTrails/issues/new?title=Feedback&body="
				+ URLEncoder.encode(body, StandardCharsets.UTF_8);
		client.keyboardHandler.setClipboard(link);
		say(client, "Link copied. Paste it into your browser.");
	}

	void turnSaves() {
		turn = (turn + 1) % 4;
	}

	int turnDegrees() {
		return turn * 90;
	}

	boolean hasArea() {
		return a != null && b != null;
	}

	boolean hasShot() {
		return !bursts.isEmpty() && recording != this;
	}

	String loadedName() {
		return loaded;
	}

	String runKeyName() {
		return run.getTranslatedKeyMessage().getString();
	}

	private void say(Minecraft client, String text) {
		status = text;
		if (client.player == null) return;
		client.player.sendSystemMessage(Component.literal("[Railgun] " + text));
	}

	private void save() {
		List<String> out = new ArrayList<>();
		if (a != null && b != null) {
			out.add(a.getX() + " " + a.getY() + " " + a.getZ() + " " + b.getX() + " " + b.getY() + " " + b.getZ() + " " + shotCharges);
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
			if (c.length > 6) shotCharges = Integer.parseInt(c[6]);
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
