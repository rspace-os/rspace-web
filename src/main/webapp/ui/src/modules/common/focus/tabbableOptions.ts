import type { CheckOptions } from "tabbable";

/**
 * Only shown controls count. Without a layout engine (jsdom) nothing has client rects, so every candidate counts as
 * shown and the first in DOM order stands in.
 */
export function tabbableOptions(): CheckOptions {
  return { displayCheck: document.body.getClientRects().length === 0 ? "none" : "full" };
}
