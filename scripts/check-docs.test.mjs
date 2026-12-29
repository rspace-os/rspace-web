import assert from "node:assert/strict";
import { test } from "node:test";
import { brokenLinks, duplicateAdrNumbers } from "./check-docs.mjs";

const exists = (path) => path === "docs/present.md";

test("reports broken inline links, images and reference definitions with their lines", () => {
  const markdown = [
    "[inline](missing.md)",
    "![image](missing.png)",
    "[by reference][ref]",
    "",
    "[ref]: ./gone.md",
  ].join("\n");

  assert.deepEqual(brokenLinks("docs/guide.md", markdown, exists), [
    "docs/guide.md:1: broken link missing.md",
    "docs/guide.md:2: broken link missing.png",
    "docs/guide.md:5: broken link ./gone.md",
  ]);
});

test("ignores examples in code, external URLs, anchors and links that resolve", () => {
  const markdown = [
    "~~~md",
    "[tilde fence](missing.md)",
    "~~~",
    "```md",
    "[backtick fence](missing.md)",
    "```",
    "`[inline code](missing.md)`",
    "[external](https://example.org/missing.md) [anchor](#section) [mail](mailto:a@b.c)",
    "[present](present.md#section) [root](/docs/present.md)",
  ].join("\n");

  assert.deepEqual(brokenLinks("docs/guide.md", markdown, exists), []);
});

test("allows the frozen ADR duplicates but reports a new one with the next free number", () => {
  const adrs = ["DevDocs/adr/0003-a.md", "DevDocs/adr/0003-b.md", "DevDocs/adr/0007-c.md", "DevDocs/adr/0007-d.md"];

  assert.deepEqual(duplicateAdrNumbers(adrs), ["DevDocs/adr: 2 ADRs numbered 0007; number the new one 0008"]);
});
