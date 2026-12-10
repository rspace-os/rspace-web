#!/usr/bin/env node
/**
 * Generates styles/dark/generated/: dark-mode colour overrides for every
 * stylesheet a JSP page or tag links, and for the <style> blocks in JSP
 * pages and tags.
 *
 * For each rule it keeps only the colour declarations and remaps the colours:
 * light surfaces and borders become dark, dark text becomes light, and
 * saturated mid-tone surfaces (the brand blues) are darkened until light text
 * on them reaches 4.5:1. Every colour declaration is emitted, changed or not,
 * so the generated rules keep the cascade of the originals: a hover rule
 * whose colour needs no change still beats its generated base rule. Only
 * declarations no current browser applies are left out, and the colour of
 * a border whose style is none.
 *
 * lightningcss parses the CSS and prints the result, merging duplicate rules
 * and overridden declarations.
 *
 * AMOLED (dark with true-black surfaces, <html class="dark amoled">) has a
 * darker panel. Only the surface mapping depends on it, so the rules are
 * generated for both palettes, and where a rule's AMOLED declarations differ,
 * a twin rule follows it with only those declarations and its selectors'
 * `:scope` narrowed to `:scope:where(.amoled)`. :where() adds no specificity
 * and the twin sits at the original's cascade position, so it wins in AMOLED
 * only. The twins are spliced into the printed dark rules, because
 * lightningcss would otherwise stop merging the rules around them: without
 * the twins the output is exactly the plain dark one.
 *
 * Each stylesheet's rules go to styles/dark/generated/<its path>, wrapped in
 *   @scope (html.dark) to (<user content>)
 * so they apply only in dark mode and never inside user-authored rich text,
 * which stays light. <axt:stylesheet> (WEB-INF/tags/stylesheet.tag) links
 * each one straight after its stylesheet unless the mode is light, and
 * scripts/darkMode.js adds those the server could not know about. The
 * hand-written styles/dark/legacy-dark.css comes last and fine-tunes them.
 *
 * Usage: node scripts/generate-legacy-dark-css.mjs [--check]
 *   --check  exit non-zero if the committed files are out of date.
 */
import { existsSync, globSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join, posix } from "node:path";
import { fileURLToPath } from "node:url";
import { transform } from "lightningcss";

const WEBAPP = join(dirname(fileURLToPath(import.meta.url)), "..", "src", "main", "webapp");
/**
 * Output: one file per source stylesheet at the same path under OUTPUT_DIR,
 * one for <style> blocks, and a manifest listing the stylesheets that have
 * one, which scripts/darkMode.js reads.
 */
const OUTPUT_DIR = "styles/dark/generated";
const TEMPLATES_OUTPUT = `${OUTPUT_DIR}/templates.css`;
const MANIFEST = `${OUTPUT_DIR}/sheets.js`;

/** Where the dark rules for `file` are written. */
const outputFor = (file) => (file.endsWith(".css") ? `${OUTPUT_DIR}/${file}` : TEMPLATES_OUTPUT);

/** Linked stylesheets that must not be converted. */
const IGNORED = [
  "styles/dark/legacy-dark.css",
  "styles/simplicity/print.css", // linked with media="print"
];

/**
 * JSP pages, tags and HTML templates that link stylesheets or hold <style>
 * blocks. The decorators come first: their stylesheets load before a page's
 * own, and the generated blocks keep that order so ties resolve as they do
 * in light mode.
 */
const DECORATORS = ["WEB-INF/decorators/default.jsp", "WEB-INF/decorators/externalPages.jsp"];
const TEMPLATES = [
  ...DECORATORS,
  ...globSync("**/*.{jsp,tag,jspf,html,htm}", {
    cwd: WEBAPP,
    exclude: (path) => /^(ui|scripts\/(bower_components|tinymce)|node_modules)(\/|$)/.test(path),
  })
    // Fontello's generated icon preview, not an RSpace page.
    .filter((path) => path !== "styles/fontello-key/demo.html")
    .filter((path) => !DECORATORS.includes(path))
    .sort(),
];

/** Every stylesheet the templates link, as webapp-relative paths, in first-linked order. */
function linkedStylesheets() {
  const sheets = new Set();
  for (const file of TEMPLATES) {
    const source = readFileSync(join(WEBAPP, file), "utf8");
    for (const m of source.matchAll(/(?:assetUrl value=|href=|url value=)['"]\/([^'"?]+\.css)['"]/g)) {
      if (!IGNORED.includes(m[1])) sheets.add(m[1]);
    }
  }
  const missing = [...sheets].filter((sheet) => !existsSync(join(WEBAPP, sheet)));
  if (missing.length) throw new Error(`Linked stylesheets not found: ${missing.join(", ")}`);
  return [...sheets];
}

/* Dark palette, matching ui/src/theme.ts and styles/dark/legacy-dark.css. */
const PANEL = { h: 197, s: 0.14, l: 0.1 };
/* AMOLED's panel (AMOLED_PANEL in ui/src/theme.ts, #0d1011). */
const AMOLED_PANEL = { h: 197, s: 0.14, l: 0.06 };
/* Highest luminance at which #e3e3e3 text keeps 4.5:1 (with some margin). */
const ACCENT_MAX_LUMINANCE = 0.1;
/* The lightest dark surface text sits on (--rs-dark-band in legacy-dark.css). */
const BAND = { r: 0x1c, g: 0x2a, b: 0x35 };

// ---------------------------------------------------------------- colours
// lightningcss parses every sRGB colour (hex, rgb(), hsl(), named) to
// { type: "rgb", r, g, b, alpha }.

function rgbToHsl({ r, g, b }) {
  const [R, G, B] = [r / 255, g / 255, b / 255];
  const max = Math.max(R, G, B);
  const min = Math.min(R, G, B);
  const l = (max + min) / 2;
  if (max === min) return { h: 0, s: 0, l };
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  const h = max === R ? (G - B) / d + (G < B ? 6 : 0) : max === G ? (B - R) / d + 2 : (R - G) / d + 4;
  return { h: h * 60, s, l };
}

function hslToRgb(h, s, l) {
  const k = (n) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  return { r: f(0) * 255, g: f(8) * 255, b: f(4) * 255 };
}

function luminance({ r, g, b }) {
  const f = (v) => {
    const c = v / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}

const hex = ({ r, g, b }) => `#${[r, g, b].map((v) => Math.round(v).toString(16).padStart(2, "0")).join("")}`;

/**
 * A light surface becomes a dark one. A saturated mid-tone surface (the
 * brand blues) is darkened until light text on it reaches 4.5:1. Dark and
 * muted surfaces stay.
 */
function darkSurface(c, panel = PANEL) {
  const y = luminance(c);
  const { h, s, l } = rgbToHsl(c);
  if (y >= 0.45) {
    const neutral = s < 0.15;
    if (neutral) return { ...c, ...hslToRgb(panel.h, panel.s, panel.l + (1 - l) * 0.6) };
    return { ...c, ...darkenTo(h, Math.min(s, 0.45), panel.l + (1 - l) * 0.6) };
  }
  if (y > ACCENT_MAX_LUMINANCE && s > 0.25) {
    // Map 0.1..0.45 onto 0.04..0.1 rather than clamping, so a hover shade
    // stays distinct from its base colour.
    const target = 0.04 + (ACCENT_MAX_LUMINANCE - 0.04) * ((y - ACCENT_MAX_LUMINANCE) / (0.45 - ACCENT_MAX_LUMINANCE));
    return { ...c, ...darkenTo(h, s, l, target) };
  }
  return c;
}

/** Lowers the lightness until the luminance is at most `target`. */
function darkenTo(h, s, l, target = ACCENT_MAX_LUMINANCE) {
  let nl = l;
  let rgb = hslToRgb(h, s, nl);
  while (luminance(rgb) > target && nl > 0.03) {
    nl -= 0.005;
    rgb = hslToRgb(h, s, nl);
  }
  return rgb;
}

/** Light shadows (highlights) become dark; dark and coloured ones stay. */
function darkShadow(c, panel = PANEL) {
  return luminance(c) >= 0.45 ? darkSurface(c, panel) : c;
}

/**
 * The legacy pages show keyboard focus as a dark grey glow, which vanishes on
 * a dark surface, so in focus rules dark greys become light.
 */
function focusShadow(c, panel = PANEL) {
  return luminance(c) < 0.2 && rgbToHsl(c).s < 0.15 ? lightText(c) : darkShadow(c, panel);
}

/**
 * Dark text becomes light. Light and mid-tone text stays, lightened where
 * needed to keep 4.5:1 on the dark surfaces (for example pure red).
 */
function lightText(c) {
  let text = c;
  if (luminance(c) < 0.2) {
    const { h, s, l } = rgbToHsl(c);
    const nl = s < 0.15 ? 0.89 - l * 0.35 : Math.max(0.68, 1 - l * 0.55);
    text = { ...c, ...hslToRgb(h, s < 0.15 ? 0 : Math.min(s, 0.85), nl) };
  }
  const target = 4.5 * (luminance(BAND) + 0.05) - 0.05;
  const { h, s, l } = rgbToHsl(text);
  for (let nl = l; luminance(text) < target && nl < 1; nl += 0.005) {
    text = { ...text, ...hslToRgb(h, s, nl) };
  }
  return text;
}

/** Light borders become dark grey; dark borders become mid grey. */
function darkBorder(c) {
  const y = luminance(c);
  const { h, s, l } = rgbToHsl(c);
  if (y >= 0.45) return { ...c, ...hslToRgb(h, Math.min(s, 0.3), 0.19 + (1 - l) * 0.4) };
  if (y < 0.03 && s < 0.15) return { ...c, ...hslToRgb(0, 0, 0.35) };
  return c;
}

/**
 * Hand-picked dark colours that replace the formulas' results, keyed by the
 * mapping and the source colour, for example
 *   ["darkSurface:#6389a8", { r: 0x3d, g: 0x5a, b: 0x73 }]
 * so a colour can be tuned everywhere it is used, without selector overrides
 * in legacy-dark.css. An entry prefixed "amoled:" (such as
 * "amoled:darkSurface:#6389a8") applies to the AMOLED twin rules instead;
 * text and border overrides apply to both, and a surface or shadow override
 * needs its "amoled:" entry.
 */
const COLOUR_OVERRIDES = new Map();

/** The palettes the rules are generated for: dark, and AMOLED's twins. */
const DARK = { name: "dark", panel: PANEL, overridePrefix: "" };
const AMOLED = { name: "amoled", panel: AMOLED_PANEL, overridePrefix: "amoled:" };

// ---------------------------------------------------------------- rules

/**
 * Rewrites a relative url() in `file` so it resolves from the generated file.
 * The result stays relative, so it keeps any context path the app runs under.
 */
function relocateUrl(url, file) {
  if (/^(data:|https?:|\/|#)/i.test(url)) return url;
  // Outside a stylesheet, relative urls resolve against the page URL,
  // which the generator cannot know.
  if (!file.endsWith(".css")) throw new Error(`${file}: relative url() outside a stylesheet: ${url}`);
  return posix.relative(posix.dirname(outputFor(file)), posix.join(posix.dirname(file), url));
}

/** The mappings whose result depends on the palette's panel. */
const PANEL_MAPPINGS = new Set(["darkSurface", "darkShadow", "focusShadow"]);

/**
 * For AMOLED, the dark override of a colour when it has no "amoled:" entry.
 * A surface override would hide AMOLED's darker panel, so it needs its own.
 */
function amoledFallback(key, fn, palette) {
  if (palette === DARK || !COLOUR_OVERRIDES.has(key)) return undefined;
  if (PANEL_MAPPINGS.has(fn.name)) throw new Error(`COLOUR_OVERRIDES has "${key}" but no "amoled:${key}".`);
  return COLOUR_OVERRIDES.get(key);
}

/**
 * A lightningcss value with every colour passed through `fn` for `palette`
 * and every url relocated.
 */
function darkValue(value, fn, file, palette) {
  if (Array.isArray(value)) return value.map((v) => darkValue(v, fn, file, palette));
  if (!value || typeof value !== "object") return value;
  if (value.type === "rgb" && value.alpha > 0) {
    const key = `${fn.name}:${hex(value)}`;
    const c = COLOUR_OVERRIDES.get(palette.overridePrefix + key) ?? amoledFallback(key, fn, palette) ?? fn(value, palette.panel);
    return { ...value, ...Object.fromEntries(["r", "g", "b"].map((k) => [k, Math.round(Math.max(0, Math.min(255, c[k])))])) };
  }
  if (typeof value.url === "string" && value.loc) return { ...value, url: relocateUrl(value.url, file) };
  return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, darkValue(v, fn, file, palette)]));
}

/** Whether any of the images is a gradient with one of the vendor prefixes. */
const prefixed = (images, prefixes) =>
  images.some((image) => image?.type === "gradient" && image.value.vendorPrefix?.some((p) => prefixes.includes(p)));

const TEXT_PROPS = new Set(["color", "fill", "stroke", "caret-color"]);
const BORDERS = /^(border(-(top|right|bottom|left|block|inline)(-(start|end))?)?|outline)$/;
const BORDER_COLOURS = /^(border(-[a-z]+)*|outline)-color$/;
const BORDER_SIDES = { border: ["top", "right", "bottom", "left"], "border-block": ["start", "end"], "border-inline": ["start", "end"] };
const CSS_WIDE = new Set(["inherit", "initial", "unset", "revert"]);

/** The colour properties a property sets, for passing a CSS-wide keyword on. */
function colourProperties(property) {
  if (property === "background") return ["background-color", "background-image"];
  if (BORDERS.test(property)) return [`${property}-color`];
  const colourful = TEXT_PROPS.has(property) || BORDER_COLOURS.test(property) || /^(background-(color|image)|(box|text)-shadow)$/.test(property);
  return colourful ? [property] : [];
}

/**
 * Returns the dark declarations for one original declaration: every colour
 * it sets, remapped or unchanged, so the generated rules keep the originals'
 * cascade. `focus` marks a rule whose selectors all match focused elements.
 */
function darkDeclarations(declaration, file, focus, palette) {
  const { property, value } = declaration;
  const dark = (fn, v = value) => darkValue(v, fn, file, palette);
  // The unprefixed declaration, which follows, sets the same colours.
  const prefix = declaration.vendorPrefix ?? value?.propertyId?.vendor_prefix ?? [];
  if (prefix.some((p) => p !== "none")) return [];
  if (property === "unparsed") {
    // lightningcss leaves `none` and CSS-wide keywords unparsed, and values
    // current browsers reject too (old IE hacks such as `#000\9`, -ms-
    // gradients, progid filters), which are dropped.
    const [token, ...rest] = value.value;
    const keyword = !rest.length && token?.value?.type === "ident" ? token.value.value.toLowerCase() : null;
    if (CSS_WIDE.has(keyword)) {
      return colourProperties(value.propertyId.property).map((p) => ({ property: "unparsed", value: { ...value, propertyId: { ...value.propertyId, property: p } } }));
    }
    return keyword === "none" && /^(background-image|(box|text)-shadow)$/.test(value.propertyId.property) ? [declaration] : [];
  }
  if (TEXT_PROPS.has(property)) return [{ ...declaration, value: dark(lightText) }];
  if (property === "background-color") return [{ ...declaration, value: dark(darkSurface) }];
  // A gradient with a prefix no current browser renders invalidates the declaration.
  if (property === "background-image") return prefixed(value, ["o", "ms"]) ? [] : [{ ...declaration, value: dark(darkSurface) }];
  if (property === "background") {
    const images = value.map((layer) => layer.image);
    if (prefixed(images, ["o", "ms"])) return [];
    // Chromium and Safari drop a shorthand with a -moz- layer and keep the
    // declaration before it. Split into longhands, the colour would apply
    // there and replace that fallback, so the shorthand stays whole.
    if (prefixed(images, ["moz"])) return [{ ...declaration, value: dark(darkSurface) }];
    return [
      { property: "background-color", value: dark(darkSurface, value.at(-1).color) },
      { property: "background-image", value: dark(darkSurface, images) },
    ];
  }
  if (property === "box-shadow" || property === "text-shadow") return [{ ...declaration, value: dark(focus ? focusShadow : darkShadow) }];
  if (BORDERS.test(property)) {
    if (["none", "hidden"].includes(value.style?.value ?? value.style)) return [];
    const colour = dark(darkBorder, value.color);
    const sides = BORDER_SIDES[property];
    return [{ property: `${property}-color`, value: sides ? Object.fromEntries(sides.map((side) => [side, colour])) : colour }];
  }
  if (BORDER_COLOURS.test(property)) return [{ ...declaration, value: dark(darkBorder) }];
  return [];
}

/**
 * Containers of user-authored rich text. They stay light in dark mode, like
 * paper, because their content carries its own colours; every @scope block
 * stops at them. Must match the boundary in styles/dark/legacy-dark.css.
 */
const USER_CONTENT = [".textFieldViewModeDiv", ".journalPageContent"];

const SCOPE = { type: "pseudo-class", kind: "scope" };

/** Anchors a selector to the scope root, <html class="dark">. */
function scopeSelector([first, ...rest]) {
  if ((first.type === "pseudo-class" && first.kind === "root") || (first.type === "type" && first.name === "html")) {
    return [SCOPE, ...rest];
  }
  return [SCOPE, { type: "combinator", value: "descendant" }, first, ...rest];
}

/** Vendor pseudo-classes and pseudo-elements invalidate the whole selector list where unsupported. */
const vendorPseudo = (c) =>
  c.type.startsWith("pseudo-") && (c.vendorPrefix?.some((p) => p !== "none") || /^-|^webkit-/.test(c.name ?? c.kind));

/** Whether a selector has no class, id or attribute, such as `table td`. */
const elementOnly = (selector) =>
  selector.every((c) => !["class", "id", "attribute"].includes(c.type) && (c.selectors ?? []).every(elementOnly));

const stats = { rules: 0, twins: 0, skipped: 0 };

/**
 * Converts CSS to its dark rules for `palette` and returns them as text, with
 * the paths of the local stylesheets it @imports. With `skipElementOnly`,
 * element-only selectors are dropped.
 */
function convert(css, file, skipElementOnly, palette) {
  const imports = [];
  const darkRule = (rule) => {
    const { selectors, declarations } = rule.value;
    const focus = selectors.every((s) => s.some((c) => c.type === "pseudo-class" && c.kind.startsWith("focus")));
    const dark = (list) => (list ?? []).flatMap((d) => darkDeclarations(d, file, focus, palette));
    const block = { declarations: dark(declarations.declarations), importantDeclarations: dark(declarations.importantDeclarations) };
    if (!(block.declarations.length + block.importantDeclarations.length)) return [];
    const kept = selectors.filter((s) => {
      if (s.some(vendorPseudo)) return false;
      if (skipElementOnly && elementOnly(s)) {
        if (palette === DARK) stats.skipped++;
        return false;
      }
      return true;
    });
    if (!kept.length) return [];
    if (palette === DARK) stats.rules++;
    return { ...rule, value: { ...rule.value, selectors: kept.map(scopeSelector), declarations: block, rules: [] } };
  };
  const { code, warnings } = transform({
    filename: file,
    // Old IE property hacks (`*zoom: 1`), which current browsers ignore; error
    // recovery would drop the declarations around them too.
    code: Buffer.from(css.replace(/(?<=[;{]\s*)[*_][a-z-]+\s*:[^;{}]*;?/gi, "")),
    errorRecovery: true,
    visitor: {
      Rule(rule) {
        if (rule.type === "style") return darkRule(rule);
        if (rule.type === "media") return rule.value.query.mediaQueries.some((q) => q.mediaType === "print") ? [] : undefined;
        if (rule.type === "supports") return undefined;
        if (rule.type === "import" && !/^(https?:)?\/\//i.test(rule.value.url)) {
          if (rule.value.media.mediaQueries.length || rule.value.supports || rule.value.layer) {
            throw new Error(`${file}: conditional @import is not supported: ${rule.value.url}`);
          }
          imports.push(rule.value.url.split("?")[0]);
        }
        return []; // @import, @font-face, @keyframes, @page and the like
      },
    },
  });
  if (warnings.length) throw new Error(`${file}:${warnings[0].loc.line}: ${warnings[0].message}`);
  // Conditional blocks whose rules were all dropped.
  const empty = /^\s*@(media|supports)[^{]*\{\s*\}/gm;
  let rules = code.toString();
  while (empty.test(rules)) rules = rules.replace(empty, "");
  return { rules: rules.trim(), imports };
}

// ---------------------------------------------------------------- main

/** The <style> blocks of a template, skipping any that use JSP expressions. */
function inlineStyles(file) {
  const source = readFileSync(join(WEBAPP, file), "utf8").replace(/<%--[\s\S]*?--%>/g, "");
  return [...source.matchAll(/<style[^>]*>([\s\S]*?)<\/style>/gi)]
    .map((m) => m[1])
    .filter((css) => !/\$\{|<%/.test(css))
    .join("\n");
}

const indent = (text) => text.replace(/^(?=.)/gm, "  ");
const limit = `to (${USER_CONTENT.join(", ")})`;

/**
 * A stylesheet's rules, with those of its local @imports first, as they load.
 * `ancestors` guards against import cycles; a sheet imported twice is emitted
 * twice, as the browser applies it twice.
 */
function sheetRules(file, ancestors, palette) {
  if (ancestors.includes(file)) throw new Error(`Import cycle: ${[...ancestors, file].join(" -> ")}`);
  const { rules, imports } = convert(readFileSync(join(WEBAPP, file), "utf8"), file, false, palette);
  const imported = imports.flatMap((path) => {
    const target = path.startsWith("/") ? path.slice(1) : posix.join(posix.dirname(file), path);
    if (!existsSync(join(WEBAPP, target))) throw new Error(`${file} imports a missing stylesheet: ${path}`);
    return sheetRules(target, [...ancestors, file], palette);
  });
  return [...imported, ...(rules ? [rules] : [])];
}

const HEADER = `/*
 * GENERATED by scripts/generate-legacy-dark-css.mjs. Do not edit; change the
 * script or override in legacy-dark.css, then run \`pnpm run css:legacy-dark\`.
 */
`;

/** Dark rules in an @scope block that stops at user-authored rich text. */
function scoped(rules) {
  return `${HEADER}\n@scope (html.dark) ${limit} {\n${indent(rules.join("\n\n"))}\n}\n`;
}

/** The generated files for `palette`, by webapp-relative path. */
function generate(palette) {
  const outputs = new Map();
  const sheets = linkedStylesheets().filter((file) => {
    const rules = sheetRules(file, [], palette);
    if (rules.length) outputs.set(outputFor(file), scoped(rules));
    return rules.length > 0;
  });
  // <style> blocks cannot be tied to the pages that render them, so they apply
  // on every page; their element-only selectors (such as \`th\`) are skipped.
  const inline = TEMPLATES.flatMap((file) => {
    const { rules } = convert(inlineStyles(file), file, true, palette);
    return rules ? [`/* ${file} */\n\n${rules}`] : [];
  });
  outputs.set(TEMPLATES_OUTPUT, scoped(inline));
  outputs.set(
    MANIFEST,
    `${HEADER}
// Stylesheets with dark rules in ${OUTPUT_DIR}/, read by scripts/darkMode.js.
window.RS_DARK_SHEETS = ${JSON.stringify(sheets, null, 2)};
`,
  );
  return { outputs, sheets, inline };
}

/** A printed selector list narrowed to AMOLED. The generator puts :scope only at the start of each selector. */
const amoledSelectors = (line) => line.replace(/:scope(?![\w-])/g, ":scope:where(.amoled)");

/**
 * The printed dark rules of `file` with each rule followed by its AMOLED twin
 * where the AMOLED rules (printed for the AMOLED palette) differ. Both print
 * line for line alike, differing only in colour values, so they are compared
 * line by line.
 */
function withTwins(file, dark, amoled) {
  const darkLines = dark.split("\n");
  const amoledLines = amoled.split("\n");
  if (darkLines.length !== amoledLines.length) {
    throw new Error(`${file}: the AMOLED rules print with a different shape from the dark ones, usually because lightningcss merged rules or declarations in one palette only (two colours that map to the same value in it). Add an "amoled:" COLOUR_OVERRIDES entry that keeps them apart.`);
  }
  const out = [];
  let rule = null; // the open style rule: its selector line and AMOLED-only declarations
  darkLines.forEach((line, i) => {
    out.push(line);
    const differs = line !== amoledLines[i];
    const style = /^( *)(:scope[^{]*)\{$/.exec(line);
    if (style) {
      if (differs) throw new Error(`${file}:${i + 1}: selectors differ between the palettes.`);
      rule = { indent: style[1], selectors: style[2], declarations: [] };
      return;
    }
    if (rule && line === `${rule.indent}}`) {
      if (rule.declarations.length) {
        stats.twins++;
        out.push("", `${rule.indent}${amoledSelectors(rule.selectors)}{`, ...rule.declarations, line);
      }
      rule = null;
      return;
    }
    if (!differs) return;
    if (!rule || !line.endsWith(";")) throw new Error(`${file}:${i + 1}: the palettes differ outside a declaration.`);
    rule.declarations.push(amoledLines[i]);
  });
  return out.join("\n");
}

const dark = generate(DARK);
const amoled = generate(AMOLED);
const { sheets, inline } = dark;
const outputs = new Map([...dark.outputs].map(([file, text]) => [file, withTwins(file, text, amoled.outputs.get(file) ?? "")]));

// The twins only add rules: without them the output is the plain dark one.
const TWIN = /\n\n *:scope:where\(\.amoled\)[^{}]*\{[^{}]*\}/g;
const changed = [...outputs].filter(([file, text]) => text.replace(TWIN, "") !== dark.outputs.get(file)).map(([file]) => file);
if (changed.length) throw new Error(`The AMOLED twin rules changed the dark rules of ${changed.join(", ")}.`);

const existing = globSync(`${OUTPUT_DIR}/**/*.{css,js}`, { cwd: WEBAPP });
if (process.argv.includes("--check")) {
  const stale = [
    ...[...outputs].filter(([file, text]) => !existsSync(join(WEBAPP, file)) || readFileSync(join(WEBAPP, file), "utf8") !== text),
    ...existing.filter((file) => !outputs.has(file)).map((file) => [file]),
  ].map(([file]) => file);
  if (stale.length) {
    console.error(`${OUTPUT_DIR} is out of date (${stale.join(", ")}); run \`pnpm run css:legacy-dark\`.`);
    process.exit(1);
  }
  console.log(`${OUTPUT_DIR} is up to date.`);
} else {
  for (const file of existing) if (!outputs.has(file)) rmSync(join(WEBAPP, file));
  for (const [file, text] of outputs) {
    mkdirSync(dirname(join(WEBAPP, file)), { recursive: true });
    writeFileSync(join(WEBAPP, file), text);
  }
  console.log(
    `Wrote ${OUTPUT_DIR}: ${stats.rules} rules and ${stats.twins} AMOLED twins from ${sheets.length} stylesheets, ${inline.length} templates' <style> blocks; skipped ${stats.skipped} element-only selectors in <style> blocks.`,
  );
}
