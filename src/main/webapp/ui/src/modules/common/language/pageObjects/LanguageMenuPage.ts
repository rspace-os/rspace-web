import { type Locator, page, userEvent } from "vitest/browser";

/** The account menu's Language entry and its submenu, on either app bar. */
export class LanguageMenuPage {
  constructor(private readonly accountMenuButtonName: RegExp) {}

  get accountMenuButton(): Locator {
    return page.getByRole("button", { name: this.accountMenuButtonName });
  }

  get languageEntry(): Locator {
    return page.getByRole("menuitem", { name: /^Language/ });
  }

  get aboutRSpace(): Locator {
    return page.getByRole("menuitem", { name: "About RSpace" });
  }

  get logOut(): Locator {
    return page.getByRole("menuitem", { name: "Log Out" });
  }

  get languages(): Locator {
    return page.getByRole("menuitemradio");
  }

  language(name: string | RegExp): Locator {
    return page.getByRole("menuitemradio", { name });
  }

  nativeName(name: string): Locator {
    return this.languages.getByText(name, { exact: true });
  }

  get notChangedAlert(): Locator {
    return page.getByRole("alert").filter({ hasText: "Your language was not changed" });
  }

  get dismiss(): Locator {
    return page.getByRole("button", { name: "Dismiss" });
  }

  /** The accessible names of the submenu's entries, in order. */
  languageNames(): string[] {
    return this.languages.elements().map((element) => element.textContent?.trim() ?? "");
  }

  /** The open submenu's popup. */
  submenu(): Element {
    const list = this.languages.elements()[0]?.closest('[role="menu"]');
    if (!list) throw new Error("The Language submenu is not open");
    return list;
  }

  /** Whether the submenu's popup opens level with the Language entry's top, where it is anchored. */
  submenuLevelWithEntry(): boolean {
    const popup = this.submenu().closest(".MuiPaper-root")?.getBoundingClientRect();
    const entry = this.languageEntry.element().getBoundingClientRect();
    return Boolean(popup && Math.abs(popup.top - entry.top) <= 1);
  }

  /** Whether every submenu entry, and each name in it, lies within the viewport's width. */
  languagesFitViewport(): boolean {
    return this.languages
      .elements()
      .flatMap((entry) => [entry, ...entry.querySelectorAll("*")])
      .every((element) => {
        const { left, right } = element.getBoundingClientRect();
        return left >= 0 && right <= window.innerWidth;
      });
  }

  /** Where the open submenu sits on screen. */
  submenuPosition(): { x: number; y: number } {
    const { x, y } = this.submenu().getBoundingClientRect();
    return { x, y };
  }

  /** Whether the MUI account menu has finished opening: no transition runs on it and nothing transforms it. */
  accountMenuSettled(): boolean {
    const accountMenu = this.languageEntry.element().closest(".MuiPaper-root");
    return Boolean(
      accountMenu && accountMenu.getAnimations().length === 0 && getComputedStyle(accountMenu).transform === "none",
    );
  }

  /** Whether the submenu's list is taller than its popup, so it scrolls. */
  submenuScrolls(): boolean {
    const list = this.languages.elements()[0]?.closest<HTMLElement>('[role="menu"]');
    const scroller = list && list.scrollHeight > list.clientHeight ? list : list?.parentElement;
    return Boolean(scroller && scroller.scrollHeight > scroller.clientHeight);
  }

  /** Whether an entry lies within its scrolling popup's visible area. */
  isVisibleInSubmenu(entry: Locator): boolean {
    const element = entry.element();
    let scroller = element.parentElement;
    while (scroller && scroller.scrollHeight <= scroller.clientHeight) scroller = scroller.parentElement;
    if (!scroller) return true;
    const item = element.getBoundingClientRect();
    const view = scroller.getBoundingClientRect();
    return item.top >= view.top && item.bottom <= view.bottom;
  }

  async openSubmenu(): Promise<void> {
    await this.accountMenuButton.click();
    await this.languageEntry.click();
  }

  async choose(name: string | RegExp): Promise<void> {
    await this.openSubmenu();
    await this.language(name).click();
  }

  async press(keys: string): Promise<void> {
    await userEvent.keyboard(keys);
  }
}
