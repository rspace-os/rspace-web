import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  type Component,
  firstComment,
  javaComponents,
  npmComponents,
  problems,
  render,
  unusedOverrides,
} from "./third-party-licenses.ts";

const APACHE = "Apache License\nVersion 2.0";
const MIT = "MIT License\n\nCopyright (c) Example";
const MIT_TEMPLATE = "MIT License\n\nCopyright (c) <year> <copyright holders>\n\nPermission is hereby granted";

function component(fields: Partial<Component> & { name: string }): Component {
  return { version: "1", license: "MIT", kind: "JavaScript", texts: [MIT], notices: [], ...fields };
}

describe("javaComponents", () => {
  const bom = {
    components: [
      {
        group: "org.example",
        name: "shipped",
        version: "1.0",
        licenses: [{ license: { id: "Apache-2.0", text: { content: Buffer.from(APACHE).toString("base64") } } }],
      },
      { group: "org.example", name: "own-file", version: "2.0", licenses: [{ license: { name: "Some Licence" } }] },
      { group: "org.example", name: "provided", version: "3.0", licenses: [{ license: { id: "MIT" } }] },
    ],
  };
  const jars = new Map([
    ["org.example:shipped:1.0", { licenses: [], notices: ["Example NOTICE"] }],
    ["org.example:own-file:2.0", { licenses: ["Own LICENSE file"], notices: [] }],
  ]);

  it("lists only shipped jars, prefers the jar's own licence file and keeps notices", () => {
    const byName = new Map(javaComponents(bom, jars, {}, new Map()).map((c) => [c.name, c]));

    assert.deepEqual(byName.get("org.example:shipped")?.texts, [APACHE]);
    assert.deepEqual(byName.get("org.example:shipped")?.notices, ["Example NOTICE"]);
    assert.equal(byName.get("org.example:own-file")?.license, "Some Licence");
    assert.deepEqual(byName.get("org.example:own-file")?.texts, ["Own LICENSE file"]);
    assert.equal(byName.has("org.example:provided"), false);
  });

  it("applies an override's licence and texts", () => {
    const overrides = { "org.example:shipped": { license: "BSD-3-Clause", texts: ["Overridden text"] } };
    const shipped = javaComponents(bom, jars, overrides, new Map()).find((c) => c.name === "org.example:shipped");
    assert.equal(shipped?.license, "BSD-3-Clause");
    assert.deepEqual(shipped?.texts, ["Overridden text"]);
    assert.deepEqual(shipped?.notices, ["Example NOTICE"]);
  });
});

describe("npmComponents", () => {
  it("falls back to the standard text for a single licence id, and applies overrides", () => {
    const components = npmComponents(
      [
        { name: "no-text", version: "1.0.0", identifier: "MIT" },
        { name: "no-id", version: "2.0.0", text: "Public domain text" },
      ],
      { "no-id": { license: "Unlicense" } },
      new Map([["MIT", MIT]]),
    );
    assert.deepEqual(components[0]?.texts, [MIT]);
    assert.equal(components[1]?.license, "Unlicense");
    assert.deepEqual(components[1]?.texts, ["Public domain text"]);
  });
});

describe("problems", () => {
  it("names each component missing a licence or a licence text", () => {
    const found = problems([
      component({ name: "fine" }),
      component({ name: "nolicence", license: "" }),
      component({ name: "notext", texts: [], notices: ["a notice"] }),
    ]);
    assert.equal(found.length, 2);
    assert.match(found[0] ?? "", /nolicence/);
    assert.match(found[1] ?? "", /notext/);
  });

  it("flags a component whose only licence text is an unfilled template", () => {
    const found = problems([
      component({ name: "templated", texts: [MIT_TEMPLATE] }),
      component({ name: "with-header", kind: "Vendored", texts: ["/* (c) Someone */", MIT_TEMPLATE] }),
      component({ name: "gpl", license: "GPL-3.0-only", texts: [`GPL\n${"terms\n".repeat(20)}<year> <name of author>`] }),
    ]);
    assert.deepEqual(found, ["JavaScript templated 1: licence text has no copyright holder (a template)"]);
  });

  it("accepts a template text when an override says why no copyright holder exists", () => {
    const components = npmComponents(
      [{ name: "no-licence-file", version: "1.0.0", identifier: "MIT" }],
      { "no-licence-file": { license: "MIT", noCopyrightHolder: "Upstream publishes no licence file" } },
      new Map([["MIT", MIT_TEMPLATE]]),
    );
    assert.deepEqual(problems(components), []);
  });
});

describe("unusedOverrides", () => {
  it("names override keys that match no shipped component", () => {
    assert.deepEqual(unusedOverrides(["shipped", "removed:lib"], [component({ name: "shipped" })]), [
      "override removed:lib: matches no shipped component",
    ]);
  });
});

describe("render", () => {
  it("lists every component and prints each distinct text once", () => {
    const output = render([
      component({ name: "a" }),
      component({ name: "b", version: "2", texts: [MIT.replaceAll("\n", "\r\n")] }),
      component({ name: "c", kind: "Java", license: "Apache-2.0", texts: [APACHE], notices: ["NOTICE c"], note: "Modified" }),
    ]);

    for (const name of ["a", "b", "c"]) assert.match(output, new RegExp(`^${name} +\\S`, "m"));
    assert.equal(output.split("Copyright (c) Example").length - 1, 1);
    assert.match(output, /NOTICE c/);
    assert.match(output, /Modified/);
  });
});

describe("firstComment", () => {
  it("returns the first block comment", () => {
    assert.equal(firstComment('"use strict";\n/*!\n * Lib 1.0\n * MIT\n */\nvar x;/* later */'), "/*!\n * Lib 1.0\n * MIT\n */");
  });

  it("returns a leading run of line comments", () => {
    assert.equal(firstComment("// Lib 1.0\n// (c) Someone\n\ncode(); // not this"), "// Lib 1.0\n// (c) Someone");
  });

  it("returns an empty string when the file has no comment", () => {
    assert.equal(firstComment("var x = 1;"), "");
  });
});
