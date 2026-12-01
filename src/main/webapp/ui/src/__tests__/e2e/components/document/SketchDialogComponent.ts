import type { Locator, Page } from "@playwright/test";

export class SketchDialogComponent {
  readonly root: Locator;
  readonly insertButton: Locator;
  private readonly canvas: Locator;

  constructor(private readonly page: Page) {
    this.root = page.getByRole("dialog").filter({ has: page.locator('iframe[src*="externalTinymcePlugins/sketch/"]') });
    this.insertButton = this.root.getByRole("button", { name: "Insert", exact: true });
    this.canvas = this.root.locator("iframe").contentFrame().locator("canvas").first();
  }

  async waitForReady(): Promise<this> {
    await this.canvas.waitFor({ state: "visible" });
    return this;
  }

  async drawStroke(): Promise<void> {
    const box = await this.canvas.boundingBox();
    if (!box) throw new Error("The sketch canvas has no bounding box.");
    await this.page.mouse.move(box.x + 100, box.y + 100);
    await this.page.mouse.down();
    await this.page.mouse.move(box.x + 250, box.y + 180, { steps: 10 });
    await this.page.mouse.up();
  }
}
