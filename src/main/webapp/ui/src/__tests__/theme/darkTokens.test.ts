import { describe, expect, it } from "vitest";
import { type AccentColor, darkTokens } from "@/accentedTheme";
import { ACCENT_COLOR as DSW } from "@/assets/branding/dsw";
import { ACCENT_COLOR as GALLERY } from "@/assets/branding/rspace/gallery";
import { ACCENT_COLOR as INVENTORY } from "@/assets/branding/rspace/inventory";
import { ACCENT_COLOR as SYSADMIN } from "@/assets/branding/rspace/sysadmin";
import { focusRingColor } from "@/util/colors";
import { type HslColor, hslContrast, hslString } from "@/util/contrast";

function parseHsl(css: string): HslColor {
  const match = /hsl\(([\d.]+)deg, ([\d.]+)%, ([\d.]+)%\)/.exec(css);
  if (!match) throw new Error(`Not an hsl() colour: ${css}`);
  return { hue: Number(match[1]), saturation: Number(match[2]), lightness: Number(match[3]) };
}

describe("darkTokens", () => {
  it.each([
    ["gallery", GALLERY],
    ["inventory", INVENTORY],
    ["sysadmin", SYSADMIN],
    ["dsw", DSW],
  ] as Array<[string, AccentColor]>)("keeps %s text readable on its dark surfaces", (_, accent) => {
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
