import type { Locator } from "vitest/browser";
import { page, userEvent } from "vitest/browser";
import materialTheme from "../../../../../theme";

/*
 * Leaflet draws the map as plain divs and SVG paths with no accessible names,
 * so the map and its shapes are found by Leaflet's class names and by the
 * fill colour each shape takes from the theme.
 */
function css(selector: string): Locator {
  return (page.elementLocator(document.body) as unknown as { locator(s: string): Locator }).locator(`css=${selector}`);
}

const shape = (colour: string): Locator => css(`.leaflet-overlay-pane path[fill="${colour}"]`);

export class MapViewerPage {
  get map(): Locator {
    return css(".leaflet-container");
  }

  get shapes(): Locator {
    return css(".leaflet-overlay-pane path");
  }

  get point(): Locator {
    return shape(materialTheme.palette.primary.main);
  }

  get box(): Locator {
    return shape(materialTheme.palette.secondary.main);
  }

  get polygon(): Locator {
    return shape(materialTheme.palette.tertiary.main);
  }

  get pointSwitch(): Locator {
    return page.getByRole("switch", { name: "Show point on map" });
  }

  get boxSwitch(): Locator {
    return page.getByRole("switch", { name: "Show box on map" });
  }

  get polygonSwitch(): Locator {
    return page.getByRole("switch", { name: "Show polygon on map" });
  }

  get attribution(): Locator {
    return page.getByRole("link", { name: "OpenStreetMap" });
  }

  async toggle(control: Locator): Promise<void> {
    await userEvent.click(control);
  }
}
