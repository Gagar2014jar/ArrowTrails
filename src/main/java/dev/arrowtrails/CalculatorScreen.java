package dev.arrowtrails;

import java.util.ArrayList;
import java.util.List;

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

		charges = box(98, 70, "Charges in test shot", chargeText);
		distance = box(242, 70, "Blocks to target", distanceText);

		button(8, H - 26, "Calculate", this::calculate);
		button(152, H - 26, "Back", () -> minecraft.gui.setScreen(new RailgunMenu(railgun)));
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
		double speed = railgun.launchSpeed(minecraft);
		if (speed <= 0) {
			result.add("Need an area, a test shot and arrows loaded.");
			return;
		}
		if (tested <= 0 || blocks < 0) {
			result.add("Enter the test shot's charges and the distance.");
			return;
		}
		railgun.setShotCharges(tested);

		int raw = rawNeeded(20 + absorption);
		// arrows lose about 0.01 speed per block flown
		double needed = raw / 2.0 + blocks * 0.01;
		int count = (int) Math.ceil(tested * needed / speed * MARGIN);

		result.add("Type: " + railgun.type() + ". Test speed: " + Math.round(speed) + " blocks/tick");
		result.add("Load " + count + " charges (includes 15% spare)");
		if (totems == 0) {
			result.add("One volley kills.");
		} else {
			result.add("Totems: fire " + (totems + 1) + " volleys, over 0.5 s apart.");
			// same tick: each arrow must beat the one before by enough to kill 1 HP + 8 absorption
			int top = raw + totems * rawNeeded(9);
			int chain = (int) Math.ceil(tested * (top / 2.0 + blocks * 0.01) / speed * MARGIN);
			result.add("One volley only works if arrow speeds climb,");
			result.add("up to " + (top + 1) / 2 + " blocks/tick (about " + chain + " charges).");
		}
		result.add("Arrow count adds hit chance, not damage.");
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 1, top - 1, left + W + 1, top + H + 1, 0xFFFF4040);
		graphics.fill(left, top, left + W, top + H, 0xF0101014);
		graphics.fill(left, top, left + W, top + 18, 0xFF24242C);
		graphics.centeredText(font, "Damage calculator", left + W / 2, top + 5, 0xFFFF4040);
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
