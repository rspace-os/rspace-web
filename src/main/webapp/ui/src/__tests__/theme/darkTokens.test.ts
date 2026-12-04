import { createTheme, type ThemeOptions } from "@mui/material/styles";
import { decomposeColor, getContrastRatio, hslToRgb, recomposeColor } from "@mui/system";
import { describe, expect, it, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import createAccentedTheme, { type AccentColor, amoledTokens, darkTokens } from "@/accentedTheme";
import { ACCENT_COLOR as DSW } from "@/assets/branding/dsw";
import { ACCENT_COLOR as GALLERY } from "@/assets/branding/rspace/gallery";
import { ACCENT_COLOR as INVENTORY } from "@/assets/branding/rspace/inventory";
import { ACCENT_COLOR as SYSADMIN } from "@/assets/branding/rspace/sysadmin";
import theme, { AMOLED_PAGE, AMOLED_PANEL, colorSchemesOf } from "@/theme";
import { focusRingColor } from "@/util/colors";
import { type HslColor, hslContrast, hslString } from "@/util/contrast";

// The themes only have colour schemes on pages that can show dark mode.
vi.mock("@/colorScheme", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/colorScheme")>()),
  darkModeAvailable: true,
}));

function parseHsl(css: string): HslColor {
  const match = /hsl\(([\d.]+)deg, ([\d.]+)%, ([\d.]+)%\)/.exec(css);
  if (!match) throw new Error(`Not an hsl() colour: ${css}`);
  return { hue: Number(match[1]), saturation: Number(match[2]), lightness: Number(match[3]) };
}

/** WCAG contrast of `fg`, composited over the opaque `bg` when translucent. */
function contrast(fg: string, bg: string): number {
  const rgb = (colour: string) => decomposeColor(colour.startsWith("hsl") ? hslToRgb(colour) : colour);
  const top = rgb(fg);
  const bottom = rgb(bg);
  const alpha = top.values[3] ?? 1;
  const values = [0, 1, 2].map((i) => Number(top.values[i]) * alpha + Number(bottom.values[i]) * (1 - alpha));
  return getContrastRatio(recomposeColor({ type: "rgb", values: values as [number, number, number] }), bg);
}

const ACCENTS = [
  ["gallery", GALLERY],
  ["inventory", INVENTORY],
  ["sysadmin", SYSADMIN],
  ["dsw", DSW],
] as Array<[string, AccentColor]>;

describe("darkTokens", () => {
  it.each(ACCENTS)("keeps %s text readable on its dark surfaces", (_, accent) => {
    const t = darkTokens(accent, false);
    const ratio = (fg: string, bg: string) => hslContrast(parseHsl(fg), parseHsl(bg));
    expect(ratio(t.contrastTextColor, t.accentedBackground)).toBeGreaterThanOrEqual(4.49);
    expect(ratio(t.contrastTextColor, t.mainAccentColor)).toBeGreaterThanOrEqual(4.49);
    expect(ratio(t.backgroundContrastTextColor, t.mainBackground)).toBeGreaterThanOrEqual(4.49);
    expect(ratio(t.linkColor, t.secondaryBackground)).toBeGreaterThanOrEqual(4.49);
    expect(ratio(t.interactiveColor, t.secondaryBackground)).toBeGreaterThanOrEqual(2.99);
    const white = hslString({ hue: 0, saturation: 0, lightness: 100 });
    const focus = focusRingColor({
      palette: { mode: "dark", primary: { main: t.mainAccentColor }, common: { white } },
    });
    expect(ratio(focus, t.secondaryBackground)).toBeGreaterThanOrEqual(3);
    expect(ratio(focus, t.accentedBackground)).toBeGreaterThanOrEqual(3);
    // The grid cell uses grey 800 (#424242) while focused.
    expect(hslContrast(parseHsl(focus), { hue: 0, saturation: 0, lightness: (66 / 255) * 100 })).toBeGreaterThanOrEqual(
      3,
    );
  });
});

describe("AMOLED", () => {
  it.each([
    ["the page", AMOLED_PAGE],
    ["a panel", AMOLED_PANEL],
  ])("keeps the dark palette's text and interactive colours readable on %s", (_, surface) => {
    const dark = colorSchemesOf(theme).dark?.palette;
    if (!dark) throw new Error("No dark scheme");
    expect(contrast(dark.text.primary, surface)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(dark.text.secondary, surface)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(dark.primary.main, surface)).toBeGreaterThanOrEqual(3);
  });

  it.each(ACCENTS)("keeps %s text readable on the AMOLED surfaces", (_, accent) => {
    const t = amoledTokens(darkTokens(accent, false));
    expect(contrast(t.backgroundContrastTextColor, t.mainBackground)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(t.backgroundContrastTextColor, t.secondaryBackground)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(t.linkColor, t.secondaryBackground)).toBeGreaterThanOrEqual(4.5);
    expect(contrast(t.interactiveColor, t.secondaryBackground)).toBeGreaterThanOrEqual(3);
  });

  it("builds the base AMOLED scheme from the dark one, with black surfaces", () => {
    const { dark, amoled } = colorSchemesOf(theme);
    expect(amoled?.palette.mode).toBe("dark");
    expect(amoled?.palette.background.default).toBe(AMOLED_PAGE);
    expect(amoled?.palette.background.paper).toBe(AMOLED_PANEL);
    expect(amoled?.palette.text.primary).toBe(dark?.palette.text.primary);
    expect(amoled?.palette.primary.dark).toBe(dark?.palette.primary.dark);
    expect(amoled?.palette.divider).toBe(dark?.palette.divider);
  });

  it("keeps the AMOLED scheme in themes derived from the standard one", () => {
    // As KetcherDialog, IntegrationCard and the stoichiometry table derive theirs.
    const derived = createTheme(theme as unknown as ThemeOptions, { shape: { borderRadius: 2 } });
    expect(colorSchemesOf(derived).amoled?.palette.background.paper).toBe(AMOLED_PANEL);
    expect(colorSchemesOf(derived).amoled?.palette.text.primary).toBe(colorSchemesOf(theme).dark?.palette.text.primary);
  });

  it.each(ACCENTS)("builds the %s AMOLED scheme from the accented dark one", (_, accent) => {
    const { dark, amoled } = colorSchemesOf(createAccentedTheme(accent));
    expect(amoled?.palette.mode).toBe("dark");
    expect(amoled?.palette.background.default).toBe(AMOLED_PAGE);
    expect(amoled?.palette.background.paper).toBe(AMOLED_PANEL);
    expect(amoled?.palette.accent.mainBackground).toBe(AMOLED_PAGE);
    expect(amoled?.palette.text.primary).toBe(dark?.palette.text.primary);
    expect(amoled?.palette.primary.dark).toBe(dark?.palette.primary.dark);
    expect(amoled?.palette.primary.light).toBe(dark?.palette.primary.light);
  });
});
