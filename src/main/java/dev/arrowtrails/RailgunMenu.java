package dev.arrowtrails;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class RailgunMenu extends Screen {
	private static final int W = 300;
	private static final int H = 216;
	private static final int ACCENT = 0xFFFF4040;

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

		button(0, 0, "Record test shot", () -> {
			railgun.record(minecraft);
			onClose();
		});
		button(1, 0, "Forget test shot", () -> railgun.forget(minecraft));
		button(0, 1, "Save railgun", () -> railgun.saveProfile(minecraft));
		button(1, 1, "Load next saved", () -> railgun.loadNextProfile(minecraft));
		button(0, 2, "Delete loaded save", () -> railgun.deleteProfile(minecraft));
		button(1, 2, "Clear area", () -> railgun.clearArea(minecraft));
		button(0, 3, "Use held item as tool", () -> railgun.useHeldAsTool(minecraft));
		button(1, 3, railgun.showsArea() ? "Area box: shown" : "Area box: hidden", () -> {
			railgun.toggleArea();
			rebuildWidgets();
		});

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.pos(left + W / 2 - 50, top + H - 26).size(100, 20).build());
	}

	private void button(int column, int row, String text, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
				.pos(left + 8 + column * 144, top + 72 + row * 24).size(140, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 1, top - 1, left + W + 1, top + H + 1, ACCENT);
		graphics.fill(left, top, left + W, top + H, 0xF0101014);
		graphics.fill(left, top, left + W, top + 18, 0xFF24242C);

		int middle = left + W / 2;
		graphics.centeredText(font, "Railgun Predictor", middle, top + 5, ACCENT);
		graphics.centeredText(font, railgun.areaLine(), middle, top + 24, 0xFFFFFFFF);
		graphics.centeredText(font, railgun.shotLine(), middle, top + 36, 0xFFFFFFFF);
		graphics.centeredText(font, railgun.toolLine(), middle, top + 48, 0xFFAAAAAA);
		graphics.centeredText(font, font.plainSubstrByWidth(railgun.status(), W - 12), middle, top + 60, 0xFFFFDD55);

		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
