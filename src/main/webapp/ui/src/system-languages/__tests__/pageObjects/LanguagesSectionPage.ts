import { type Locator, page, userEvent } from "vitest/browser";

/** System > Configuration with the Languages section; its controls sit in the island's open shadow root. */
export class LanguagesSectionPage {
  get languagesButton(): Locator {
    return page.getByRole("link", { name: "Languages", exact: true });
  }

  get systemSettingsButton(): Locator {
    return page.getByRole("link", { name: "System Settings", exact: true });
  }

  get heading(): Locator {
    return page.getByRole("heading", { name: "Languages", exact: true });
  }

  /** The page's save bar's Save button, which is hidden while nothing has changed. */
  get save(): Locator {
    return page.getByRole("button", { name: /^(Save|Saved)$/ });
  }

  get discard(): Locator {
    return page.getByRole("button", { name: "Discard", exact: true });
  }

  get search(): Locator {
    return page.getByRole("combobox", { name: "Search settings" });
  }

  /** A search result, named by its setting's label. */
  searchResult(label: string): Locator {
    return page.getByRole("option", { name: new RegExp(`^${label}`) });
  }

  /** A button in the section menu. */
  sectionLink(title: string): Locator {
    return page
      .getByRole("navigation", { name: "Settings sections" })
      .getByRole("button", { name: new RegExp(`^${title}`) });
  }

  get reload(): Locator {
    return page.getByRole("button", { name: "Reload", exact: true });
  }

  get retry(): Locator {
    return page.getByRole("button", { name: "Retry", exact: true });
  }

  get alert(): Locator {
    return page.getByRole("alert");
  }

  get status(): Locator {
    return page.getByRole("status").filter({ hasText: /^Saved$/ });
  }

  get saveFailedStatus(): Locator {
    return page.getByRole("status").filter({ hasText: "Your changes could not be saved" });
  }

  get tableRegion(): Locator {
    return page.getByRole("region", { name: "Enabled Languages" });
  }

  get enabledCount(): Locator {
    return page.getByText(/\d+ of \d+ enabled/);
  }

  audience(name: "everyone" | "choose" | "browser"): Locator {
    const label = {
      everyone: "Everyone uses the default language",
      choose: "People choose, starting from the default",
      browser: "People choose, starting from their browser language",
    }[name];
    return page.getByRole("radio", { name: label, exact: true });
  }

  /** A row's checkbox, named by the Enabled column and the language. */
  enabled(languageName: string): Locator {
    return page.getByRole("checkbox", { name: `Enabled, ${languageName}`, exact: true });
  }

  /** A row's radio, named by the Default column and the language. */
  defaultRadio(languageName: string): Locator {
    return page.getByRole("radio", { name: `Default, ${languageName}`, exact: true });
  }

  async open(): Promise<void> {
    await this.languagesButton.click();
  }

  async saveChanges(): Promise<void> {
    await this.save.click();
  }

  async tabTo(target: Locator, maxTabs = 20): Promise<void> {
    const element = target.element();
    for (let i = 0; i < maxTabs; i++) {
      if (element.matches(":focus")) return;
      await userEvent.keyboard("{Tab}");
    }
  }

  async press(key: "Space" | "Tab" | "Shift+Tab" | "ArrowDown" | "ArrowUp"): Promise<void> {
    if (key === "Space") await userEvent.keyboard(" ");
    else if (key === "Shift+Tab") await userEvent.keyboard("{Shift>}{Tab}{/Shift}");
    else await userEvent.keyboard(`{${key}}`);
  }
}
