#!/usr/bin/env node
// Writes src/main/webapp/ui/dist/third-party-licenses.txt, the licences of
// every third-party component the WAR ships. How it is built and how to fix a
// failure: DevDocs/DeveloperNotes/ThirdPartyLicenses.md.
//
//   pnpm run licenses
import { existsSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";

export type Component = {
  name: string;
  version: string;
  license: string;
  kind: "Java" | "JavaScript" | "Vendored";
  texts: string[];
  notices: string[];
  note?: string;
  /** Why the licence text may be a template: upstream names no copyright holder anywhere. */
  noCopyrightHolder?: string;
};

/** A fix for a component's licence data, from scripts/third-party/vendored.json. */
export type Override<Text = string> = { license: string; source?: string; texts?: Text[]; noCopyrightHolder?: string };

type BomLicense = { license?: { id?: string; name?: string; text?: { content: string } }; expression?: string };
type Bom = { components: { group?: string; name: string; version: string; licenses?: BomLicense[] }[] };
type LicenceFiles = { licenses: string[]; notices: string[] };
type NpmLicense = { name: string; version: string; identifier?: string; text?: string; notices?: string[] };

type TextSource = { file: string } | { header: string };
type VendoredFile = {
  vendored: {
    name: string;
    version: string;
    license: string;
    path: string;
    modified?: string;
    source?: string;
    texts: TextSource[];
  }[];
  copied: string[];
  overrides: Record<string, Override<TextSource>>;
};

/** Override first, then the package's own texts, then the standard text for its licence id. */
function withOverride(
  kind: Component["kind"],
  own: Omit<Component, "kind">,
  override: Override | undefined,
  standardTexts: Map<string, string>,
): Component {
  const license = override?.license ?? own.license;
  const texts = override?.texts ?? (own.texts.length > 0 ? own.texts : standardText(license, standardTexts));
  return { ...own, kind, license, texts, noCopyrightHolder: override?.noCopyrightHolder };
}

/** @param jars licence files per shipped jar, keyed group:artifact:version; SBOM entries without one are not shipped. */
export function javaComponents(
  bom: Bom,
  jars: Map<string, LicenceFiles>,
  overrides: Record<string, Override>,
  standardTexts: Map<string, string>,
): Component[] {
  return bom.components.flatMap((entry) => {
    const jar = jars.get(`${entry.group}:${entry.name}:${entry.version}`);
    if (!jar) return [];
    const name = `${entry.group}:${entry.name}`;
    const licenses = entry.licenses ?? [];
    const bomTexts = licenses.flatMap((l) =>
      l.license?.text ? [Buffer.from(l.license.text.content, "base64").toString("utf8")] : [],
    );
    const own = {
      name,
      version: entry.version,
      license: licenses.map((l) => l.license?.id ?? l.license?.name ?? l.expression ?? "").filter(Boolean).join(", "),
      texts: jar.licenses.length > 0 ? jar.licenses : bomTexts,
      notices: jar.notices,
    };
    return [withOverride("Java", own, overrides[name], standardTexts)];
  });
}

export function npmComponents(
  entries: NpmLicense[],
  overrides: Record<string, Override>,
  standardTexts: Map<string, string>,
): Component[] {
  return entries.map((entry) => {
    const own = {
      name: entry.name,
      version: entry.version,
      license: entry.identifier ?? "",
      texts: entry.text ? [entry.text] : [],
      notices: entry.notices ?? [],
    };
    return withOverride("JavaScript", own, overrides[entry.name], standardTexts);
  });
}

function standardText(license: string, standardTexts: Map<string, string>): string[] {
  const text = standardTexts.get(license);
  return text ? [text] : [];
}

export function problems(components: Component[]): string[] {
  return components.flatMap((c) => {
    const label = `${c.kind} ${c.name} ${c.version}`.trim();
    if (!c.license) return [`${label}: no licence`];
    if (c.texts.length === 0) return [`${label}: no licence text`];
    if (!c.noCopyrightHolder && c.texts.every(isTemplate)) return [`${label}: licence text has no copyright holder (a template)`];
    return [];
  });
}

/** Override keys that match no shipped component: a removed dependency or a typo. */
export function unusedOverrides(keys: string[], components: Component[]): string[] {
  const names = new Set(components.map((c) => c.name));
  return keys.filter((key) => !names.has(key)).map((key) => `override ${key}: matches no shipped component`);
}

/** SPDX's MIT and BSD texts start with "Copyright (c) <year> <owner>"; GPL-style placeholders sit in a late appendix. */
function isTemplate(text: string): boolean {
  return /<(year|owner|copyright holders?)>/i.test(text.split("\n").slice(0, 5).join("\n"));
}

/** The first block comment, or the first run of consecutive line comments, in a source file. */
export function firstComment(source: string): string {
  const match = /\/\*[\s\S]*?\*\/|(?:^[ \t]*\/\/.*(?:\n|$))+/m.exec(source);
  return match ? match[0].trimEnd() : "";
}

function normalise(text: string): string {
  return text
    .replaceAll("\r\n", "\n")
    .split("\n")
    .map((line) => line.trimEnd())
    .join("\n")
    .trim();
}

const KIND_HEADINGS: Record<Component["kind"], string> = {
  Java: "Java libraries",
  JavaScript: "JavaScript packages",
  Vendored: "Other bundled files (scripts, styles and fonts)",
};

export function render(components: Component[]): string {
  const textNumbers = new Map<string, number>();
  const numbersFor = (c: Component) =>
    [...c.texts, ...c.notices].map((raw) => {
      const text = normalise(raw);
      if (!textNumbers.has(text)) textNumbers.set(text, textNumbers.size + 1);
      return textNumbers.get(text);
    });

  const lines = [
    "Third-party software in RSpace",
    "==============================",
    "",
    "RSpace includes the third-party software listed below. The license texts and",
    "notices follow the lists. Each is printed once; the Texts column gives the",
    "numbers of the texts that apply to a component.",
  ];
  for (const kind of Object.keys(KIND_HEADINGS) as Component["kind"][]) {
    const ofKind = components
      .filter((c) => c.kind === kind)
      .sort((a, b) => a.name.localeCompare(b.name) || a.version.localeCompare(b.version));
    if (ofKind.length === 0) continue;
    const [header, ...rows] = table([
      ["Name", "Version", "Texts", "License"],
      ...ofKind.map((c) => [c.name, c.version, numbersFor(c).join(", "), c.license]),
    ]);
    const heading = `${KIND_HEADINGS[kind]} (${ofKind.length})`;
    lines.push("", heading, "-".repeat(heading.length), header ?? "");
    ofKind.forEach((c, i) => lines.push(rows[i] ?? "", ...(c.note ? [`    ${c.note}`] : [])));
  }
  lines.push("", "License texts and notices", "=========================");
  for (const [text, number] of textNumbers) lines.push("", `[${number}]`, "", text);
  return `${lines.join("\n")}\n`;
}

function table(rows: string[][]): string[] {
  const widths = rows[0]?.map((_, column) => Math.max(...rows.map((row) => row[column]?.length ?? 0))) ?? [];
  return rows.map((row) =>
    row
      .map((cell, column) => (column === row.length - 1 ? cell : cell.padEnd(widths[column] ?? 0)))
      .join("  ")
      .trimEnd(),
  );
}

const root = path.resolve(import.meta.dirname, "..");
const ui = path.join(root, "src/main/webapp/ui");
const thirdParty = path.join(root, "target/third-party");

function readRepoFile(relativePath: string): string {
  return readFileSync(path.join(root, relativePath), "utf8");
}

function resolveTexts(sources: TextSource[]): string[] {
  return sources.map((source) => {
    if ("file" in source) return readRepoFile(source.file);
    const comment = firstComment(readRepoFile(source.header));
    if (!comment) throw new Error(`${source.header} has no comment to use as a licence header`);
    return comment;
  });
}

function readLicenceFiles(directory: string, recursive: boolean): LicenceFiles {
  const files = readdirSync(directory, { recursive, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.join(entry.parentPath, entry.name))
    .sort();
  const read = (pattern: RegExp) =>
    files.filter((file) => pattern.test(path.basename(file))).map((file) => readFileSync(file, "utf8"));
  return { licenses: read(/^(LICEN[CS]E|COPYING)/i), notices: read(/^NOTICE/i) };
}

/** unpack-dependencies, with useRepositoryLayout, makes a group/artifact/version folder for every runtime jar. */
function readJars(directory: string, bom: Bom): Map<string, LicenceFiles> {
  const jars = new Map<string, LicenceFiles>();
  for (const { group = "", name, version } of bom.components) {
    const jarDirectory = path.join(directory, ...group.split("."), name, version);
    if (existsSync(jarDirectory)) jars.set(`${group}:${name}:${version}`, readLicenceFiles(jarDirectory, true));
  }
  return jars;
}

function copiedPackages(names: string[]): NpmLicense[] {
  const require = createRequire(path.join(ui, "package.json"));
  return names.map((name) => {
    const directory = path.dirname(require.resolve(`${name}/package.json`));
    const pkg = JSON.parse(readFileSync(path.join(directory, "package.json"), "utf8")) as {
      version: string;
      license?: string;
    };
    const { licenses, notices } = readLicenceFiles(directory, false);
    return { name, version: pkg.version, identifier: pkg.license, text: licenses.join("\n\n") || undefined, notices };
  });
}

function main(): void {
  const data = JSON.parse(readRepoFile("scripts/third-party/vendored.json")) as VendoredFile;
  const spdxDir = path.join(root, "scripts/third-party/licenses/spdx");
  const standardTexts = new Map(
    readdirSync(spdxDir).map((file) => [path.basename(file, ".txt"), readFileSync(path.join(spdxDir, file), "utf8")]),
  );
  const overrides: Record<string, Override> = Object.fromEntries(
    Object.entries(data.overrides).map(([key, o]) => [key, { ...o, texts: o.texts && resolveTexts(o.texts) }]),
  );
  const vendored: Component[] = data.vendored.map((v) => {
    if (!existsSync(path.join(root, v.path))) throw new Error(`Vendored path ${v.path} does not exist`);
    return { name: v.name, version: v.version, license: v.license, kind: "Vendored", texts: resolveTexts(v.texts), notices: [], note: v.modified };
  });
  const bom = JSON.parse(readFileSync(path.join(thirdParty, "bom.json"), "utf8")) as Bom;
  const vite = JSON.parse(readFileSync(path.join(ui, "dist/.vite/licenses.json"), "utf8")) as NpmLicense[];

  const components = [
    ...javaComponents(bom, readJars(path.join(thirdParty, "jars"), bom), overrides, standardTexts),
    ...npmComponents([...vite, ...copiedPackages(data.copied)], overrides, standardTexts),
    ...vendored,
  ];
  const found = [...problems(components), ...unusedOverrides(Object.keys(overrides), components)];
  if (found.length > 0) {
    console.error(`Third-party licences: fix these in scripts/third-party/vendored.json:\n  ${found.join("\n  ")}`);
    process.exit(1);
  }
  const output = path.join(ui, "dist/third-party-licenses.txt");
  writeFileSync(output, render(components));
  console.log(`Wrote ${components.length} components to ${path.relative(root, output)}`);
}

if (import.meta.main) main();
