package dev.arrowtrails;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class RailgunMenu extends Screen {
	private static final int W = 300;
	private static final int H = 224;
	private static final int ACCENT = 0xFFFF4040;
	private static final int DONE = 0xFF55FF55;
	private static final int TODO = 0xFFFFFFFF;
	private static final int HINT = 0xFFAAAAAA;

	private final Railgun railgun;
	private int left;
	private int top;

	public RailgunMenu(Railgun railgun) {
		super(Component.literal("Railgun"));
		this.railgun = railgun;
	}

	@Override
	protected void init() {
		left = (width - W) / 2;
		top = (height - H) / 2;

		button(0, 46, "Use held item as tool", () -> railgun.useHeldAsTool(minecraft));
		button(1, 46, "Clear area", () -> railgun.clearArea(minecraft));
		button(0, 100, "Record test shot", () -> {
			railgun.record(minecraft);
			onClose();
		});
		button(1, 100, "Forget test shot", () -> railgun.forget(minecraft));
		button(0, 154, "Saved railguns...", () -> minecraft.gui.setScreen(new SavedScreen(railgun)));
		button(1, 154, railgun.showsArea() ? "Hide area box" : "Show area box", () -> {
			railgun.toggleArea();
			rebuildWidgets();
		});

		button(0, H - 26, "Damage calculator...", () -> minecraft.gui.setScreen(new CalculatorScreen(railgun)));
		button(1, H - 26, "Done", this::onClose);
	}

	private void button(int column, int y, String text, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
				.pos(left + 8 + column * 144, top + y).size(140, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 1, top - 1, left + W + 1, top + H + 1, ACCENT);
		graphics.fill(left, top, left + W, top + H, 0xF0101014);
		graphics.fill(left, top, left + W, top + 18, 0xFF24242C);
		graphics.centeredText(font, "Railgun Predictor", left + W / 2, top + 5, ACCENT);

		step(graphics, 22, "1. " + railgun.areaLine(), "Hold your tool: left-click and right-click two corners",
				railgun.hasArea());
		step(graphics, 76, "2. " + railgun.shotLine(), "Load the cannon, record, then fire once",
				railgun.hasShot());
		String using = railgun.loadedName().isEmpty() ? "" : "  (using " + railgun.loadedName() + ")";
		step(graphics, 130, "3. Predict" + using, "Press " + railgun.runKeyName() + " in game to show or hide lines",
				railgun.hasArea() && railgun.hasShot());

		line(graphics, railgun.status(), 184, 0xFFFFDD55);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	private void step(GuiGraphicsExtractor graphics, int y, String title, String hint, boolean done) {
		line(graphics, title, y, done ? DONE : TODO);
		line(graphics, hint, y + 11, HINT);
	}

	private void line(GuiGraphicsExtractor graphics, String text, int y, int color) {
		graphics.centeredText(font, font.plainSubstrByWidth(text, W - 12), left + W / 2, top + y, color);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
