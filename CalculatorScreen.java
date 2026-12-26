package dev.arrowtrails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** How many charges the loaded railgun needs to kill a target. */
public class CalculatorScreen extends Screen {
	private static final int W = 300;
	private static final int H = 236;
	private static final double MARGIN = 1.15;

	private static final String[] ARMOR = {"Netherite", "Diamond", "Iron", "None"};
	private static final int[] DEFENSE = {20, 20, 15, 0};
	private static final int[] TOUGHNESS = {12, 8, 0, 0};

	// remembered while the game is running
	private static int armor = 0;
	private static int protection = 4;
	private static int totems = 2;
	private static int absorption = 0;
	private static String distanceText = "20";

	private final Railgun railgun;
	private final List<String> result = new ArrayList<>();
	private EditBox charges;
	private EditBox distance;
	private String chargeText;
	private int left;
	private int top;

	public CalculatorScreen(Railgun railgun) {
		super(Component.literal("Damage calculator"));
		this.railgun = railgun;
		chargeText = railgun.shotCharges() > 0 ? Integer.toString(railgun.shotCharges()) : "";
	}

	@Override
	protected void init() {
		left = (width - W) / 2;
		top = (height - H) / 2;

		button(8, 22, "Armor: " + ARMOR[armor], () -> armor = (armor + 1) % ARMOR.length);
		button(152, 22, "Protection: " + protection, () -> protection = (protection + 1) % 5);
		button(8, 46, "Totems: " + totems, () -> totems = (totems + 1) % 3);
		button(152, 46, "Absorption: " + absorption + " HP", () -> absorption = (absorption + 4) % 20);

		int measured = railgun.targetDistance(minecraft);
		if (measured >= 0) distanceText = Integer.toString(measured);

		charges = box(98, 70, "Charges in test shot", chargeText);
		distance = box(242, 70, "Blocks to target", distanceText);

		button(80, H - 26, "Calculate", this::calculate);
		for (Button tab : Tabs.create(minecraft, railgun, left, top, 2)) addRenderableWidget(tab);
	}

	private EditBox box(int x, int y, String name, String value) {
		EditBox box = new EditBox(font, left + x, top + y, 50, 20, Component.literal(name));
		box.setMaxLength(4);
		box.setValue(value);
		addRenderableWidget(box);
		return box;
	}

	private void button(int x, int y, String text, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> {
			chargeText = charges.getValue();
			distanceText = distance.getValue();
			action.run();
			if (!text.equals("Back")) {
				if (!text.equals("Calculate")) result.clear();
				rebuildWidgets();
			}
		}).pos(left + x, top + y).size(140, 20).build());
	}

	/** Damage left after netherite-style armor and Protection. */
	private static double reduced(double damage) {
		double toughness = 2 + TOUGHNESS[armor] / 4.0;
		double defense = Math.min(20, Math.max(DEFENSE[armor] / 5.0, DEFENSE[armor] - damage / toughness));
		int enchant = armor == 3 ? 0 : protection * 4;
		return damage * (1 - defense / 25) * (1 - enchant / 25.0);
	}

	private static int rawNeeded(double health) {
		int damage = 1;
		while (damage < 5000 && reduced(damage) < health) damage++;
		return damage;
	}

	private static int parse(String text) {
		try {
			return Integer.parseInt(text.trim());
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private void calculate() {
		result.clear();
		int tested = parse(chargeText);
		int blocks = parse(distanceText);
		List<Double> speeds = railgun.launchSpeeds(minecraft);
		if (speeds.isEmpty()) {
			result.add("Need an area, a test shot and arrows loaded.");
			return;
		}
		if (tested <= 0 || blocks < 0) {
			result.add("Enter the test shot's charges and the distance.");
			return;
		}
		railgun.setShotCharges(tested);

		double fastest = 0;
		for (double speed : speeds) fastest = Math.max(fastest, speed);
		boolean aimed = railgun.targetBox(minecraft) != null;
		if (aimed) blocks = railgun.targetDistance(minecraft);
		// arrows lose about 0.01 speed per block flown
		double needed = rawNeeded(20 + absorption) / 2.0 + blocks * 0.01;
		int minimum = Math.max(1, (int) Math.ceil(tested * needed / fastest * MARGIN));

		int count = minimum;
		List<int[]> best = hits(speeds, (double) count / tested, blocks, aimed);
		double chance = chance(best);
		int step = Math.max(1, minimum / 8);
		for (int c = Math.max(1, aimed ? minimum / 2 : minimum + step); c <= minimum * 3; c += step) {
			List<int[]> found = hits(speeds, (double) c / tested, blocks, aimed);
			double odds = chance(found);
			if (odds > chance + 0.02) {
				chance = odds;
				count = c;
				best = found;
			}
		}

		result.add("Type: " + railgun.type() + ", " + speeds.size() + " arrows");
		result.add("Load " + count + " charges");
		result.add(aimed ? best.size() + " arrows hit " + railgun.targetName() + " (" + blocks + " blocks)"
				: "No target (press T in game), assuming all hit");
		result.add((totems == 0 ? "Kill chance: " : "Kill through " + totems + " totem(s): ")
				+ Math.round(chance * 100) + "%");
		if (chance < 0.05) {
			result.add(aimed && best.isEmpty() ? "Nothing reaches the target. Check your aim."
					: "Put arrows at different distances from the charges.");
		}
	}

	private List<int[]> hits(List<Double> speeds, double scale, int blocks, boolean aimed) {
		if (aimed) return railgun.targetHits(minecraft, scale);
		List<int[]> hits = new ArrayList<>();
		for (double speed : speeds) {
			hits.add(new int[] {0, (int) Math.ceil(Math.max(0, speed * scale - blocks * 0.01) * 2)});
		}
		return hits;
	}

	/** Share of random same-tick hit orders that kill through all totems. */
	private double chance(List<int[]> hits) {
		List<int[]> order = new ArrayList<>(hits);
		Random random = new Random(1);
		int kills = 0;
		for (int round = 0; round < 300; round++) {
			Collections.shuffle(order, random);
			order.sort((x, y) -> Integer.compare(x[0], y[0]));
			double health = 20 + absorption;
			int spare = totems;
			int last = 0;
			int since = -100;
			for (int[] hit : order) {
				int damage = hit[1];
				if (hit[0] - since >= 10) {
					health -= reduced(damage);
					since = hit[0];
					last = damage;
				} else if (damage > last) {
					// during the hit cooldown only the extra damage counts
					health -= reduced(damage - last);
					last = damage;
				}
				if (health > 0) continue;
				if (spare == 0) {
					kills++;
					break;
				}
				spare--;
				health = 9; // 1 HP plus 8 absorption from the totem
			}
		}
		return kills / 300.0;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 1, top - 1, left + W + 1, top + H + 1, 0xFFFF4040);
		graphics.fill(left, top, left + W, top + H, 0xF0101014);
		graphics.centeredText(font, "Test charges:", left + 52, top + 76, 0xFFFFFFFF);
		graphics.centeredText(font, "Distance:", left + 196, top + 76, 0xFFFFFFFF);

		for (int i = 0; i < result.size(); i++) {
			graphics.centeredText(font, font.plainSubstrByWidth(result.get(i), W - 12), left + W / 2,
					top + 100 + i * 14, i == 1 ? 0xFF55FF55 : 0xFFFFFFFF);
		}
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
