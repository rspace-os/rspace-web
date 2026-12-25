import { describe, expect, test } from "vitest";
import { server } from "vitest/browser";
import { emulateHighContrast } from "@/__tests__/pageObjects/accessibility";
import { islandRoot, languagesArea, setUpConfigPage } from "./fixtures/configPage";
import { LanguagesSectionPage } from "./pageObjects/LanguagesSectionPage";

const sectionPage = new LanguagesSectionPage();
setUpConfigPage();

describe("Languages island styles", () => {
  test("keeps the legacy page and the island's styles apart", async () => {
    const legacyHeadingWeight = getComputedStyle(document.getElementById("legacyHeading") as HTMLElement).fontWeight;
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();

    // Into the island: the body's Arial at 76% and its colour stop at the shadow host.
    const root = islandRoot();
    const rootStyle = getComputedStyle(root);
    expect(rootStyle.fontFamily).toMatch(/^"?Noto Sans Variable"?/);
    expect(rootStyle.fontSize).toBe("16px");
    expect(rootStyle.color).toMatch(/^oklch\(0\.148 0\.004 228\.8/);
    expect(rootStyle.backgroundColor).toMatch(/oklch\(1 0 0\)|rgb\(255, 255, 255\)/);
    // rem sizing follows the document root, which Bootstrap 3 leaves at 16px here.
    expect(getComputedStyle(document.documentElement).fontSize).toBe("16px");
    // A row is at least 2.75rem tall.
    const englishRow = sectionPage.enabled("English (United States)").element().closest("[data-setting]");
    expect(englishRow?.getBoundingClientRect().height).toBe(44);

    // Out of the island: no preflight reaches the page, and the document gains only @property and @font-face.
    expect(getComputedStyle(document.getElementById("legacyHeading") as HTMLElement).fontWeight).toBe(
      legacyHeadingWeight,
    );
    const documentRules = document.adoptedStyleSheets.flatMap((sheet) => [...sheet.cssRules]);
    expect(documentRules.length).toBeGreaterThan(0);
    expect(documentRules.every((rule) => rule instanceof CSSPropertyRule || rule instanceof CSSFontFaceRule)).toBe(
      true,
    );
  });

  test("draws a focus ring from Tailwind's registered properties", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.audience("choose")).toBeVisible();
    await sectionPage.tabTo(sectionPage.audience("choose"));
    const radio = sectionPage.audience("choose").element();
    expect(radio.matches(":focus-visible")).toBe(true);
    // ring-3 is a box-shadow built from --tw-* properties that only @property gives defaults.
    expect(getComputedStyle(radio).boxShadow).not.toBe("none");
    expect(getComputedStyle(radio).boxShadow).toMatch(/3px/);
  });

  test("uses the CJK font stack of the page's language", async () => {
    document.documentElement.setAttribute("lang", "zh");
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    expect(getComputedStyle(islandRoot()).fontFamily).toContain("Noto Sans SC Variable");
  });

  test("raises contrast when the user asks for more", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    const host = languagesArea().firstElementChild as HTMLElement;
    const normal = getComputedStyle(host).getPropertyValue("--muted-foreground").trim();
    expect(normal).toBe("oklch(0.52 0.021 213.5)");
    // Media emulation is Chromium-only.
    if (server.browser !== "chromium") return;
    await emulateHighContrast();
    await expect
      .poll(() => getComputedStyle(host).getPropertyValue("--muted-foreground").trim())
      .toBe("oklch(0.46 0.021 213.5)");
  });
});
