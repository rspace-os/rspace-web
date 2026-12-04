import islandCss from "@/modules/common/styles/index.css?inline";

/*
 * The SPA's stylesheet (Tailwind and the Base UI kit's theme), adapted for a Base UI island in a shadow root on a JSP
 * page, where the document never loads it:
 * - `@property` and `@font-face` rules have no effect inside a shadow root (Tailwind v4's `--tw-*` defaults come from
 *   `@property`), so they move to the document, once per page;
 * - theme.css declares its tokens on `:root`, which matches nothing inside a shadow root, so those selectors become
 *   `:host` forms. Tailwind's own theme and preflight already target `:root, :host`. The island is light-only: JSP
 *   pages have no dark mode, and `.dark` cannot cross the boundary.
 */

/** `:root` selectors as the shadow host sees them; the host matches only `:host` and `:host()`. */
function hostSelector(selector: string): string {
  return selector
    .replaceAll(":root:not(.dark)", ":host")
    .replace(/:root:lang\(([^)]*)\)/g, ":host(:lang($1))")
    .replace(/:root(?![\w-])/g, ":host");
}

function isGroupingRule(rule: CSSRule): rule is CSSRule & { cssRules: CSSRuleList; deleteRule(index: number): void } {
  return "cssRules" in rule && "deleteRule" in rule;
}

/** Moves document-only rules out of `rules` into `documentRules`, and rewrites `:root` selectors, depth first. */
function adapt(rules: CSSRuleList, deleteRule: (index: number) => void, documentRules: string[]): void {
  for (let index = rules.length - 1; index >= 0; index--) {
    const rule = rules[index];
    if (!rule) continue;
    if (rule instanceof CSSPropertyRule || rule instanceof CSSFontFaceRule) {
      documentRules.unshift(rule.cssText);
      deleteRule(index);
      continue;
    }
    if (rule instanceof CSSStyleRule && rule.selectorText.includes(":root")) {
      rule.selectorText = hostSelector(rule.selectorText);
    }
    if (isGroupingRule(rule)) adapt(rule.cssRules, (i) => rule.deleteRule(i), documentRules);
  }
}

/** Splits a stylesheet into the rules a shadow root can use and those only the document can apply. */
function splitIslandStyles(cssText: string): { shadow: CSSStyleSheet; document: CSSStyleSheet } {
  const shadow = new CSSStyleSheet();
  shadow.replaceSync(cssText);
  const documentRules: string[] = [];
  adapt(shadow.cssRules, (index) => shadow.deleteRule(index), documentRules);
  const documentSheet = new CSSStyleSheet();
  documentSheet.replaceSync(documentRules.join("\n"));
  return { shadow, document: documentSheet };
}

/*
 * Inheritable properties would otherwise cross from the legacy page into the island. `all` leaves custom properties
 * alone, and the rule sits in the first layer, so preflight's `:host` rules and every utility still win.
 */
const HOST_RESET = "@layer theme { :host { all: initial; display: block; } }";

// Parsed once per page: the stylesheet never changes, and every open of the section adopts the same sheets.
let styles: { shadow: CSSStyleSheet[]; document: CSSStyleSheet } | undefined;

/** Gives a shadow root the island's styles, and the document the rules that only work there. */
export function adoptIslandStyles(shadowRoot: ShadowRoot): void {
  if (!styles) {
    const reset = new CSSStyleSheet();
    reset.replaceSync(HOST_RESET);
    const split = splitIslandStyles(islandCss);
    styles = { shadow: [reset, split.shadow], document: split.document };
  }
  if (!document.adoptedStyleSheets.includes(styles.document)) {
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, styles.document];
  }
  shadowRoot.adoptedStyleSheets = styles.shadow;
}
