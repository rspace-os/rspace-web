import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { expect } from "@playwright/test";
import { dynamicUserTest as test } from "@/__tests__/e2e/fixtures/dynamicUser";

const currentDir = dirname(fileURLToPath(import.meta.url));
const IMAGE_PATH = resolve(currentDir, "../inventory/fixtures/container_preview.png");

test.describe("Workspace editor uploads", () => {
  test("As a user, I can upload an image from my computer into a document field", async ({ pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("New List of Materials");

    await field.insertImageAttachment(IMAGE_PATH);

    await expect(field.imageElement).toHaveAttribute("alt", "image container_preview.png");

    const document = await editor.saveAndView();
    const savedField = await document.getFieldViewContent("New List of Materials");
    await expect(savedField.getByRole("img", { name: "image container_preview.png" })).toBeVisible();
  });

  test("As a user, my sketch is saved once however many times I click Insert", async ({ page, pageWorkspace }) => {
    await pageWorkspace.open();
    const editor = await pageWorkspace.createBasicDocument();
    const field = await editor.getField("New List of Materials");
    const sketch = await field.openSketch();
    await sketch.drawStroke();

    let saveRequests = 0;
    await page.route("**/image/ajax/saveSketch", async (route) => {
      saveRequests++;
      await new Promise((resolve) => setTimeout(resolve, 2_000));
      await route.continue();
    });
    for (let click = 0; click < 4; click++) {
      await sketch.insertButton.click();
    }

    await expect(sketch.root).toBeHidden();
    await expect(field.sketchImages).toHaveCount(1);
    expect(saveRequests).toBe(1);
  });
});
