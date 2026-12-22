import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import {
  type Component,
  decodeText,
  firstComment,
  javaComponents,
  licenceFileKind,
  npmComponents,
  problems,
  render,
  staleOverrides,
  upstreamLicence,
  unmatchedJarFolders,
  unusedOverrides,
  withNotices,
  writeLicencesFile,
} from "./third-party-licenses.ts";

const APACHE = "Apache License\nVersion 2.0";
const APACHE_SUMMARY = "This library is licensed under the Apache License 2.0; see http://www.apache.org/licenses/";
const MIT = "MIT License\n\nCopyright (c) Example";
const OFL = "SIL OPEN FONT LICENSE\nVersion 1.1";
const MIT_TEMPLATE = "MIT License\n\nCopyright (c) <year> <copyright holders>\n\nPermission is hereby granted";
const base64 = (text: string) => ({ content: Buffer.from(text).toString("base64") });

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
        licenses: [{ license: { id: "Apache-2.0", text: base64(APACHE) } }],
      },
      { group: "org.example", name: "own-file", version: "2.0", licenses: [{ license: { name: "Some Licence" } }] },
      { group: "org.example", name: "provided", version: "3.0", licenses: [{ license: { id: "MIT" } }] },
      {
        group: "org.example",
        name: "summary",
        version: "4.0",
        licenses: [
          { license: { id: " Apache-2.0 ", text: base64(APACHE) } },
          { license: { id: "GPL-2.0", text: base64("404: Not Found") } },
          { license: { id: "BSD-4-Clause", text: base64(MIT_TEMPLATE) } },
        ],
      },
    ],
  };
  const jars = new Map([
    ["org.example:shipped:1.0", { licenses: [], notices: ["Example NOTICE"] }],
    ["org.example:own-file:2.0", { licenses: ["Own LICENSE file"], notices: [] }],
    ["org.example:summary:4.0", { licenses: [APACHE_SUMMARY, " \n"], notices: [] }],
  ]);

  it("lists only shipped jars, prefers the jar's own licence file and keeps notices", () => {
    const byName = new Map(javaComponents(bom, jars, {}, new Map()).map((c) => [c.name, c]));

    assert.deepEqual(byName.get("org.example:shipped")?.texts, [APACHE]);
    assert.deepEqual(byName.get("org.example:shipped")?.notices, ["Example NOTICE"]);
    assert.equal(byName.get("org.example:own-file")?.license, "Some Licence");
    assert.deepEqual(byName.get("org.example:own-file")?.texts, ["Own LICENSE file"]);
    assert.equal(byName.has("org.example:provided"), false);
  });

  it("adds a declared text the jar's files lack, and drops blank, error-page and template texts", () => {
    const summary = javaComponents(bom, jars, {}, new Map()).find((c) => c.name === "org.example:summary");
    assert.equal(summary?.license, "Apache-2.0, GPL-2.0, BSD-4-Clause");
    assert.deepEqual(summary?.texts, [APACHE_SUMMARY, APACHE]);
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
  it("adds the standard text when the package's own text is only a summary", () => {
    const entry = { name: "summary", version: "1.0.0", identifier: "Apache-2.0", text: APACHE_SUMMARY };
    const [summary] = npmComponents([entry], {}, new Map([["Apache-2.0", APACHE]]));
    assert.deepEqual(summary?.texts, [APACHE_SUMMARY, APACHE]);
  });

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

  it("adds the standard text for an override's licence id to the package's own text", () => {
    const GPL = "GNU GENERAL PUBLIC LICENSE\nVersion 2";
    const [tinymce] = npmComponents(
      [{ name: "editor", version: "1.0.0", identifier: "SEE LICENSE IN license.md", text: "GPL or commercial terms" }],
      { editor: { license: "GPL-2.0-or-later" } },
      new Map([["GPL-2.0-or-later", GPL]]),
    );
    assert.deepEqual(tinymce?.texts, ["GPL or commercial terms", GPL]);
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
      component({ name: "zero-bsd", license: "0BSD", texts: ["Copyright (C) YEAR by AUTHOR EMAIL\n\nPermission"] }),
      component({ name: "font", license: "OFL-1.1", texts: [`${OFL}\r\n`] }),
    ], [OFL]);
    assert.deepEqual(found, [
      "JavaScript templated 1: licence text has no copyright holder (a template)",
      "JavaScript zero-bsd 1: licence text has no copyright holder (a template)",
      "JavaScript font 1: licence text has no copyright holder (a template)",
    ]);
  });

  it("treats YEAR and AUTHOR as placeholders only on a copyright line", () => {
    const isc = "Copyright (c) 2015 Someone\nPermission to use\nTHE SOFTWARE IS PROVIDED AS IS AND THE AUTHOR DISCLAIMS";
    assert.deepEqual(problems([component({ name: "isc", license: "ISC", texts: [`ISC\n${isc}`] })]), []);
  });

  it("flags an MIT, BSD or ISC component when no text names a copyright holder", () => {
    const found = problems([
      component({ name: "header-only", kind: "Vendored", texts: ["/*! Lib 1.0 by @someone */", MIT_TEMPLATE] }),
      component({ name: "c-line", kind: "Vendored", texts: ["//  (c) 2010 Someone", MIT_TEMPLATE] }),
      component({ name: "prose", kind: "Vendored", texts: ["// Dual-licensed and\n// is copyright 2008 Someone.", MIT_TEMPLATE] }),
      component({ name: "apache", license: "Apache-2.0", texts: [APACHE] }),
    ]);
    assert.deepEqual(found, ["Vendored header-only 1: MIT needs a copyright notice, but no text names a holder"]);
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

describe("staleOverrides", () => {
  const upstream = [{ file: "scripts/third-party/licenses/lib.txt" }];
  const checked = upstreamLicence("MIT", []);

  it("passes a version bump that leaves the package's own licence data unchanged", () => {
    const overrides = { lib: { license: "MIT", checked, texts: upstream } };
    assert.deepEqual(staleOverrides(overrides, [component({ name: "lib", version: "2.0", upstream: checked })]), []);
  });

  it("names an override whose package's own licence data changed", () => {
    const overrides = { lib: { license: "MIT", checked, texts: upstream } };
    const now = upstreamLicence("MIT", [MIT]);
    assert.deepEqual(staleOverrides(overrides, [component({ name: "lib", version: "2.0", upstream: now })]), [
      `override lib: 2.0's own licence data changed from "${checked}" to "${now}"; re-check the override's texts, then update checked`,
    ]);
  });

  it("requires checked only for texts copied from upstream, and says what to set", () => {
    const overrides = {
      copied: { license: "MIT", texts: upstream },
      standard: { license: "MIT", texts: [{ file: "scripts/third-party/licenses/spdx/MIT.txt" }] },
    };
    assert.deepEqual(staleOverrides(overrides, [component({ name: "copied", upstream: checked })]), [
      `override copied: texts copied from upstream need "checked"; it is now "${checked}"`,
    ]);
  });
});

describe("upstreamLicence", () => {
  it("ignores layout but not wording in the package's own licence files", () => {
    assert.equal(upstreamLicence("MIT", []), "MIT; no licence files");
    assert.equal(upstreamLicence("", [MIT]), upstreamLicence("", [MIT.replaceAll("\n", " ")]));
    assert.notEqual(upstreamLicence("MIT", [MIT]), upstreamLicence("MIT", [`${MIT} and others`]));
  });
});

describe("withNotices", () => {
  it("adds each bundled package's notices, and names notices with no licence entry", () => {
    const { entries, unmatched } = withNotices(
      [{ name: "lib", version: "1.0.0", identifier: "MIT" }],
      new Map([
        ["lib@1.0.0", ["Lib NOTICE"]],
        ["other@2.0.0", ["Other NOTICE"]],
      ]),
    );
    assert.deepEqual(entries[0]?.notices, ["Lib NOTICE"]);
    assert.deepEqual(unmatched, ["bundled package other@2.0.0: has notices but no entry in Vite's licence data"]);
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

describe("licenceFileKind", () => {
  it("finds licence and notice files by name in any case, and every file in a licences folder", () => {
    assert.equal(licenceFileKind("META-INF/license.txt"), "license");
    assert.equal(licenceFileKind("COPYING"), "license");
    assert.equal(licenceFileKind("META-INF/licenses/ASM"), "license");
    assert.equal(licenceFileKind("META-INF/notice.txt"), "notice");
    assert.equal(licenceFileKind("META-INF/MANIFEST.MF"), undefined);
  });

  it("finds prefixed licence files in META-INF, nested NOTICE files and third-party notices", () => {
    assert.equal(licenceFileKind("META-INF/FastDoubleParser-LICENSE"), "license");
    assert.equal(licenceFileKind("META-INF/misc_licenses.txt"), "license");
    assert.equal(licenceFileKind("okhttp3/internal/publicsuffix/NOTICE"), "notice");
    assert.equal(licenceFileKind("THIRD_PARTY_NOTICES"), "notice");
    assert.equal(licenceFileKind("META-INF/services/org.example.LicenseService"), undefined);
  });
});

describe("decodeText", () => {
  it("reads UTF-8, and falls back to Latin-1 for older licence files", () => {
    assert.equal(decodeText(Buffer.from("W3C® licence", "utf8")), "W3C® licence");
    assert.equal(decodeText(Buffer.from("W3C® licence", "latin1")), "W3C® licence");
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

describe("with a build folder", () => {
  let root = "";
  const write = (relativePath: string, content: string) => {
    mkdirSync(path.dirname(path.join(root, relativePath)), { recursive: true });
    writeFileSync(path.join(root, relativePath), content);
  };
  const bom = { components: [{ group: "org.example", name: "lib", version: "1.0", licenses: [{ license: { id: "MIT" } }] }] };

  beforeEach(() => {
    root = mkdtempSync(path.join(tmpdir(), "third-party-licenses-"));
    write("scripts/third-party/licenses/spdx/MIT.txt", MIT_TEMPLATE);
    write("scripts/third-party/vendored.json", JSON.stringify({ vendored: [], copied: [], overrides: {} }));
    write("target/third-party/bom.json", JSON.stringify(bom));
    write("target/third-party/jars/org/example/lib/1.0/META-INF/LICENSE", MIT);
    write("pkg/NOTICE", "Pkg NOTICE");
    write(
      "src/main/webapp/ui/dist/.vite/licenses.json",
      JSON.stringify([{ name: "pkg", version: "1.0.0", identifier: "MIT", text: MIT }]),
    );
    write(
      "src/main/webapp/ui/dist/.vite/bundled-packages.json",
      JSON.stringify([{ name: "pkg", version: "1.0.0", directory: path.join(root, "pkg") }]),
    );
  });

  afterEach(() => rmSync(root, { recursive: true, force: true }));

  it("writes the licences file with jar texts and bundled package notices", () => {
    writeLicencesFile(root);
    const output = readFileSync(path.join(root, "src/main/webapp/ui/dist/third-party-licenses.txt"), "utf8");
    assert.match(output, /^org\.example:lib +1\.0/m);
    assert.match(output, /Pkg NOTICE/);
  });

  it("fails when a vendored path no longer exists", () => {
    const vendored = { name: "Gone", version: "1", license: "MIT", path: "gone.js", texts: [] };
    write("scripts/third-party/vendored.json", JSON.stringify({ vendored: [vendored], copied: [], overrides: {} }));
    assert.throws(() => writeLicencesFile(root), /Vendored path gone\.js does not exist/);
  });

  it("fails when an unpacked jar folder has no SBOM entry", () => {
    write("target/third-party/jars/org/example/unlisted/2.0/META-INF/LICENSE", MIT);
    assert.throws(() => writeLicencesFile(root), /jar folder org\/example\/unlisted: no SBOM entry/);
    assert.deepEqual(unmatchedJarFolders(path.join(root, "target/third-party/jars"), bom), [
      "jar folder org/example/unlisted: no SBOM entry",
    ]);
  });
});
