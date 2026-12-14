import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it } from "vitest";

/** One element: only the attributes the public view script reads and writes. */
class FakeElement {
  readonly attributes: Map<string, string>;

  constructor(attributes: Record<string, string>) {
    this.attributes = new Map(Object.entries(attributes).map(([name, value]) => [name.toLowerCase(), value]));
  }

  attr(name: string, value?: string) {
    if (value === undefined) return this.attributes.get(name.toLowerCase());
    this.attributes.set(name.toLowerCase(), value);
    return this;
  }

  removeAttr(name: string) {
    this.attributes.delete(name.toLowerCase());
    return this;
  }

  css() {
    return this;
  }
}

function collection(elements: FakeElement[]) {
  return Object.assign([...elements], {
    each(callback: (index: number) => void) {
      elements.forEach((_, index) => {
        callback(index);
      });
    },
  });
}

/** Rewrites one internal link on a public page, given what the publiclink lookup returns for it. */
function rewriteLink(globalId: string, lookupResponse: string) {
  const link = new FakeElement({ class: "linkedRecord", "data-globalId": globalId, href: `/globalId/${globalId}` });
  const jquery = Object.assign(
    (target: string | FakeElement) => {
      if (target instanceof FakeElement) return target;
      return collection(target === ".linkedRecord" ? [link] : []);
    },
    {
      get: () => ({
        done: (handler: (response: string) => void) => {
          handler(lookupResponse);
        },
      }),
    },
  );
  const source = readFileSync(
    resolve(__dirname, "../../../scripts/pages/workspace/editor/public_documentView.js"),
    "utf8",
  );
  // Top-level consts are not sandbox properties, so return the function as the script's last value.
  const disableLinks = runInNewContext(`${source}\n;disableLinkedDocumentsAndLinkedFiles`, {
    $: jquery,
    window: {},
  }) as () => void;
  disableLinks();
  return link.attr("href");
}

describe("public page link rewriting", () => {
  it.each([
    ["a published document", "SD1", "docLink", "/public/publishedView/document/docLink"],
    ["a published notebook", "NB2", "nbLink", "/public/publishedView/notebook/nbLink"],
    [
      "an unpublished entry of a published notebook",
      "SD3",
      "nbLink?initialRecordToDisplay=3",
      "/public/publishedView/notebook/nbLink?initialRecordToDisplay=3",
    ],
  ])("points a link to %s at its public page", (_, globalId, lookupResponse, expectedHref) => {
    expect(rewriteLink(globalId, lookupResponse)).toBe(expectedHref);
  });

  it("disables a link to a record with no public page", () => {
    expect(rewriteLink("SD4", "")).toBeUndefined();
  });
});
