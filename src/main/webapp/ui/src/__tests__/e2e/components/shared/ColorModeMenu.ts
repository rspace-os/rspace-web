import type { Locator, Page } from "@playwright/test";
import type { ColorMode } from "@/__tests__/e2e/assertions/colorMode";
import { AppHeader } from "./AppHeader";

const LABELS: Record<ColorMode, string> = {
  system: "System",
  light: "Light",
  dark: "Dark",
  amoled: "AMOLED black",
};

/** The colour mode items in the app bar's account menu. */
export class ColorModeMenu {
  private readonly header: AppHeader;
  /** The item shown instead of the modes where the browser cannot show the page dark. */
  readonly switchToDark: Locator;

  constructor(private readonly page: Page) {
    this.header = new AppHeader(page);
    // The menu renders in a shadow root, which role locators pierce.
    this.switchToDark = page.getByRole("menuitem", { name: /Switch to dark mode/ });
  }

  /** The radio item for a mode. */
  item(mode: ColorMode): Locator {
    return this.page.getByRole("menuitemradio", { name: LABELS[mode], exact: true });
  }

  /** Every mode's radio item. */
  get items(): Locator {
    return this.page.getByRole("menuitemradio");
  }

  /** Resolves once the menu has finished opening, so its colours are final. */
  async open(): Promise<void> {
    await this.header.openAccountMenu();
    const menu = this.page.getByRole("menu");
    await menu.waitFor({ state: "visible" });
    // The menu's paper fades in.
    await menu.evaluate(async (list) => {
      const opening = (list.parentElement ?? list)
        .getAnimations({ subtree: true })
        .filter((animation) => animation.effect?.getTiming().iterations !== Number.POSITIVE_INFINITY);
      // A cancelled animation (the menu re-rendering while it opens) rejects
      // `finished` with an AbortError; it has stopped either way.
      await Promise.all(opening.map((animation) => animation.finished.catch(() => undefined)));
    });
  }

  async close(): Promise<void> {
    await this.page.keyboard.press("Escape");
    await this.page.getByRole("menu").waitFor({ state: "hidden" });
  }

  /** Chooses a mode; resolves once the menu has closed, not once the page has switched. */
  async choose(mode: ColorMode): Promise<void> {
    await this.open();
    await this.item(mode).click();
    await this.page.getByRole("menu").waitFor({ state: "hidden" });
  }
}
