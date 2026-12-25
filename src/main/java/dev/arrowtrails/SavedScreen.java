package dev.arrowtrails;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** List of saved railguns: name, load, rename, delete. */
public class SavedScreen extends Screen {
	private static final int W = 300;
	private static final int H = 208;
	private static final int ROWS = 5;

	private final Railgun railgun;
	private List<String> names;
	private EditBox box;
	private String typed = "";
	private String askDelete = "";
	private int page;
	private int left;
	private int top;

	public SavedScreen(Railgun railgun) {
		super(Component.literal("Saved railguns"));
		this.railgun = railgun;
	}

	@Override
	protected void init() {
		left = (width - W) / 2;
		top = (height - H) / 2;
		names = railgun.savedNames();
		page = Math.max(0, Math.min(page, (names.size() - 1) / ROWS));

		box = new EditBox(font, left + 8, top + 22, 184, 20, Component.literal("Name"));
		box.setMaxLength(24);
		box.setHint(Component.literal("Type a name..."));
		box.setValue(typed);
		addRenderableWidget(box);
		button(196, 22, 96, "Save current", () -> railgun.saveProfile(minecraft, box.getValue()));

		for (int i = 0; i < ROWS && page * ROWS + i < names.size(); i++) {
			String name = names.get(page * ROWS + i);
			int y = 50 + i * 22;
			button(140, y, 44, "Load", () -> railgun.loadProfile(minecraft, name));
			button(186, y, 54, "Rename", () -> railgun.renameProfile(minecraft, name, box.getValue()));
			button(242, y, 50, askDelete.equals(name) ? "Sure?" : "Delete", () -> {
				if (askDelete.equals(name)) {
					railgun.deleteProfile(minecraft, name);
					askDelete = "";
				} else {
					askDelete = name;
				}
			});
		}

		button(8, H - 26, 30, "<", () -> page--);
		button(42, H - 26, 30, ">", () -> page++);
		button(W - 108, H - 26, 100, "Back", () -> minecraft.gui.setScreen(new RailgunMenu(railgun)));
	}

	private void button(int x, int y, int w, String text, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> {
			typed = box.getValue();
			action.run();
			if (!text.equals("Back")) rebuildWidgets();
		}).pos(left + x, top + y).size(w, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 1, top - 1, left + W + 1, top + H + 1, 0xFFFF4040);
		graphics.fill(left, top, left + W, top + H, 0xF0101014);
		graphics.fill(left, top, left + W, top + 18, 0xFF24242C);
		graphics.centeredText(font, "Saved railguns", left + W / 2, top + 5, 0xFFFF4040);

		if (names.isEmpty()) {
			graphics.centeredText(font, "Nothing saved yet", left + W / 2, top + 90, 0xFFAAAAAA);
		}
		for (int i = 0; i < ROWS && page * ROWS + i < names.size(); i++) {
			String name = names.get(page * ROWS + i);
			String shown = font.plainSubstrByWidth(name, 126);
			int color = name.equals(railgun.loadedName()) ? 0xFF55FF55 : 0xFFFFFFFF;
			graphics.centeredText(font, shown, left + 72, top + 56 + i * 22, color);
		}
		graphics.centeredText(font, font.plainSubstrByWidth(railgun.status(), W - 12), left + W / 2, top + 166,
				0xFFFFDD55);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
