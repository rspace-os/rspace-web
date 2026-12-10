import { type Locator, page } from "vitest/browser";

export class GalaxyPage {
  server(alias: string): Locator {
    return page.getByRole("radio", { name: alias, exact: true });
  }
}
