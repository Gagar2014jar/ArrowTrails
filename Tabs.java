package dev.arrowtrails;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** The Setup / Saved / Calculator bar shown on every page. */
final class Tabs {
	private static final String[] NAMES = {"Setup", "Saved", "Calculator"};

	static List<Button> create(Minecraft client, Railgun railgun, int left, int top, int current) {
		List<Button> tabs = new ArrayList<>();
		for (int i = 0; i < NAMES.length; i++) {
			int page = i;
			Button button = Button.builder(Component.literal(NAMES[i]), b -> client.gui.setScreen(
							page == 0 ? new RailgunMenu(railgun)
									: page == 1 ? new SavedScreen(railgun) : new CalculatorScreen(railgun)))
					.pos(left + 1 + i * 100, top).size(98, 18).build();
			button.active = i != current; // the open page is greyed out
			tabs.add(button);
		}
		return tabs;
	}
}
