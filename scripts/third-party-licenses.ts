#!/usr/bin/env node
// Writes src/main/webapp/ui/dist/third-party-licenses.txt, the licences of
// every third-party component the WAR ships. How it is built and how to fix a
// failure: DevDocs/DeveloperNotes/ThirdPartyLicenses.md.
//
//   pnpm run licenses
import { createHash } from "node:crypto";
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
  /** The package's own licence data, before any override; see upstreamLicence. */
  upstream?: string;
};

/** A fix for a component's licence data, from scripts/third-party/vendored.json. */
export type Override<Text = string> = {
  license: string;
  /** The package's own licence data when the texts were checked; required when they were copied from upstream. */
  checked?: string;
  source?: string;
  texts?: Text[];
  noCopyrightHolder?: string;
};

type BomLicense = { license?: { id?: string; name?: string; text?: { content: string } }; expression?: string };
type Bom = { components: { group?: string; name: string; version: string; licenses?: BomLicense[] }[] };
type LicenceFiles = { licenses: string[]; notices: string[] };
type NpmLicense = { name: string; version: string; identifier?: string; text?: string; notices?: string[] };
type BundledPackage = { name: string; version: string; directory: string };

export type TextSource = { file: string } | { header: string };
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

/**
 * Override first; then the package's own texts plus each declared text they lack (summary files, mislabelled
 * jars); then the declared texts alone; then the standard text for its licence id.
 */
function withOverride(
  kind: Component["kind"],
  own: Omit<Component, "kind">,
  declared: string[],
  override: Override | undefined,
  standardTexts: Map<string, string>,
): Component {
  const license = override?.license ?? own.license;
  const files = own.texts.filter(isUsable);
  const fileWords = files.map(words);
  const overrideStandard = override && !override.texts ? standardText(override.license, standardTexts) : [];
  const usableDeclared = [...declared, ...overrideStandard].filter(isUsable);
  const missing = usableDeclared.filter((t) => !isTemplate(t) && !fileWords.some((w) => w.includes(opening(t))));
  const texts = [[...files, ...missing], usableDeclared, standardText(license, standardTexts)].find((t) => t.length);
  return {
    ...own,
    kind,
    license,
    texts: override?.texts ?? texts ?? [],
    noCopyrightHolder: override?.noCopyrightHolder,
    upstream: upstreamLicence(own.license, own.texts),
  };
}

/** What a package itself says about its licence: its licence id and a fingerprint of its own licence files. */
export function upstreamLicence(license: string, texts: string[]): string {
  const files = texts.filter(isUsable);
  const id = license || "no licence";
  if (files.length === 0) return `${id}; no licence files`;
  const hash = createHash("sha256").update(files.map(words).sort().join("\n")).digest("hex").slice(0, 8);
  return `${id}; ${files.length} licence file${files.length === 1 ? "" : "s"} ${hash}`;
}

/**
 * Blank texts and HTTP error pages are not licences. cyclonedx-core-java ships "404: Not Found" as its text for
 * deprecated SPDX ids such as GPL-2.0, and the SBOM copies it.
 */
function isUsable(text: string): boolean {
  return text.trim() !== "" && !/^\d{3}: /.test(text.trim());
}

/** A text's words, ignoring case, punctuation and layout. */
function words(text: string): string {
  return text.toLowerCase().replaceAll("https:", "http:").replace(/[^a-z0-9]+/g, " ").trim();
}

/** Enough of a licence's opening words to recognise it inside another copy. */
function opening(text: string): string {
  return words(text).slice(0, 300);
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
      license: licenses
        .map((l) => (l.license?.id ?? l.license?.name ?? l.expression ?? "").trim())
        .filter(Boolean)
        .join(", "),
      texts: jar.licenses,
      notices: jar.notices,
    };
    return [withOverride("Java", own, bomTexts, overrides[name], standardTexts)];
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
      license: entry.identifier?.trim() ?? "",
      texts: entry.text ? [entry.text] : [],
      notices: entry.notices ?? [],
    };
    const declared = standardText(own.license, standardTexts);
    return withOverride("JavaScript", own, declared, overrides[entry.name], standardTexts);
  });
}

/**
 * Vite's licence data keeps one licence file per package, so NOTICE files are read from each bundled package's
 * folder. A package with notices but no licence entry would lose them, so it is reported.
 */
export function withNotices(
  entries: NpmLicense[],
  notices: Map<string, string[]>,
): { entries: NpmLicense[]; unmatched: string[] } {
  const keys = new Set(entries.map((e) => `${e.name}@${e.version}`));
  return {
    entries: entries.map((e) => ({ ...e, notices: [...(e.notices ?? []), ...(notices.get(`${e.name}@${e.version}`) ?? [])] })),
    unmatched: [...notices.keys()]
      .filter((key) => !keys.has(key))
      .map((key) => `bundled package ${key}: has notices but no entry in Vite's licence data`),
  };
}

function standardText(license: string, standardTexts: Map<string, string>): string[] {
  const text = standardTexts.get(license);
  return text ? [text] : [];
}

/** @param holderlessTexts standard texts that leave out the copyright line their licence asks for, such as OFL-1.1 */
export function problems(components: Component[], holderlessTexts: string[] = []): string[] {
  const holderless = new Set(holderlessTexts.map(words));
  const namesNoHolder = (text: string) => isTemplate(text) || holderless.has(words(text));
  return components.flatMap((c) => {
    const label = `${c.kind} ${c.name} ${c.version}`.trim();
    if (!c.license) return [`${label}: no licence`];
    if (c.texts.length === 0) return [`${label}: no licence text`];
    if (c.noCopyrightHolder) return [];
    if (c.texts.every(namesNoHolder)) return [`${label}: licence text has no copyright holder (a template)`];
    if (/MIT|BSD|ISC/.test(c.license) && ![...c.texts, ...c.notices].some(namesHolder))
      return [`${label}: ${c.license} needs a copyright notice, but no text names a holder`];
    return [];
  });
}

/**
 * Override texts copied from upstream replace the package's own, so they are re-checked when the package's own
 * licence data changes. A version bump that leaves it unchanged passes.
 */
export function staleOverrides(overrides: Record<string, Override<TextSource>>, components: Component[]): string[] {
  return Object.entries(overrides).flatMap(([key, o]) => {
    const matching = components.filter((c) => c.name === key && c.upstream !== undefined);
    if (!o.checked) {
      const copied = o.texts?.some(
        (t) => "file" in t && t.file.startsWith(UPSTREAM_TEXTS) && !t.file.startsWith(SPDX_TEXTS),
      );
      if (!copied) return [];
      const current = matching.map((c) => `"${c.upstream}"`).join(" or ");
      return [`override ${key}: texts copied from upstream need "checked"${current ? `; it is now ${current}` : ""}`];
    }
    return matching
      .filter((c) => c.upstream !== o.checked)
      .map(
        (c) =>
          `override ${key}: ${c.version}'s own licence data changed from "${o.checked}" to "${c.upstream}"; ` +
          "re-check the override's texts, then update checked",
      );
  });
}

const UPSTREAM_TEXTS = "scripts/third-party/licenses/";
const SPDX_TEXTS = `${UPSTREAM_TEXTS}spdx/`;

/** Override keys that match no shipped component: a removed dependency or a typo. */
export function unusedOverrides(keys: string[], components: Component[]): string[] {
  const names = new Set(components.map((c) => c.name));
  return keys.filter((key) => !names.has(key)).map((key) => `override ${key}: matches no shipped component`);
}

const COPYRIGHT_LINE = /^\W*(copyright\b|\(c\)|©)(?!\s+notice)/i;

function isPlaceholderLine(line: string): boolean {
  return /<(year|owner|copyright holders?)>/i.test(line) || /\b(YEAR|AUTHOR)\b/.test(line);
}

/**
 * SPDX's MIT and BSD texts start with "Copyright (c) <year> <owner>", 0BSD with "Copyright (C) YEAR by AUTHOR";
 * GPL-style placeholders sit in a late appendix.
 */
function isTemplate(text: string): boolean {
  return text
    .split("\n")
    .slice(0, 5)
    .some((line) => COPYRIGHT_LINE.test(line) && isPlaceholderLine(line));
}

/** A filled-in copyright line, such as "Copyright (c) 2020 Someone", "(c) 2010 Someone" or "is copyright 2008 Someone". */
function namesHolder(text: string): boolean {
  return text
    .split("\n")
    .some(
      (line) =>
        !isPlaceholderLine(line) &&
        ((COPYRIGHT_LINE.test(line) && /[\p{L}\d]/u.test(line.replace(COPYRIGHT_LINE, ""))) ||
          /(copyright|\(c\)|©)\s*(\(c\)|©)?\s*\d{4}/i.test(line)),
    );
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
  Vendored: "Other bundled files (copied code, styles and fonts)",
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

/**
 * Licence or notice file, by name in any case. Jars such as byte-buddy keep bundled licences in a licenses/ folder,
 * and jackson-core prefixes them in META-INF (FastDoubleParser-LICENSE).
 */
export function licenceFileKind(relativePath: string): "license" | "notice" | undefined {
  const name = path.basename(relativePath);
  if (/^(NOTICE|THIRD.?PARTY.?NOTICE)/i.test(name)) return "notice";
  if (
    /^(LICEN[CS]E|COPYING)/i.test(name) ||
    /^META-INF\/[^/]*licen[cs]e/i.test(relativePath) ||
    /(^|\/)licen[cs]es?\//i.test(relativePath)
  )
    return "license";
  return undefined;
}

/** Most licence files are UTF-8; some older ones are Latin-1 and would otherwise print replacement characters. */
export function decodeText(bytes: Buffer): string {
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    return bytes.toString("latin1");
  }
}

function readLicenceFiles(directory: string, recursive: boolean): LicenceFiles {
  const files = readdirSync(directory, { recursive, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.relative(directory, path.join(entry.parentPath, entry.name)))
    .sort();
  const read = (kind: "license" | "notice") =>
    files.filter((file) => licenceFileKind(file) === kind).map((file) => decodeText(readFileSync(path.join(directory, file))));
  return { licenses: read("license"), notices: read("notice") };
}

function jarDirectory(directory: string, { group = "", name, version }: Bom["components"][number]): string {
  return path.join(directory, ...group.split("."), name, version);
}

/** unpack-dependencies, with useRepositoryLayout, makes a group/artifact/version folder for every runtime jar. */
function readJars(directory: string, bom: Bom): Map<string, LicenceFiles> {
  const jars = new Map<string, LicenceFiles>();
  for (const entry of bom.components) {
    const folder = jarDirectory(directory, entry);
    if (existsSync(folder)) jars.set(`${entry.group}:${entry.name}:${entry.version}`, readLicenceFiles(folder, true));
  }
  return jars;
}

/** Folders the unpack step made that no SBOM entry names: a shipped jar the licences file would leave out. */
export function unmatchedJarFolders(directory: string, bom: Bom): string[] {
  const jarFolders = new Set(bom.components.map((entry) => jarDirectory(directory, entry)));
  const onTheWay = new Set([...jarFolders].flatMap((folder) => ancestors(directory, folder)));
  const unmatched: string[] = [];
  const walk = (folder: string) => {
    for (const entry of readdirSync(folder, { withFileTypes: true })) {
      const child = path.join(folder, entry.name);
      if (jarFolders.has(child)) continue;
      if (entry.isDirectory() && onTheWay.has(child)) walk(child);
      else unmatched.push(`jar folder ${path.relative(directory, child)}: no SBOM entry`);
    }
  };
  walk(directory);
  return unmatched;
}

function ancestors(top: string, folder: string): string[] {
  const parent = path.dirname(folder);
  return parent === top || parent === folder ? [] : [parent, ...ancestors(top, parent)];
}

function readBundledNotices(file: string): Map<string, string[]> {
  const packages = JSON.parse(readFileSync(file, "utf8")) as BundledPackage[];
  return new Map(
    packages.flatMap(({ name, version, directory }) => {
      const { notices } = readLicenceFiles(directory, false);
      return notices.length > 0 ? [[`${name}@${version}`, notices] as const] : [];
    }),
  );
}

function copiedPackages(ui: string, names: string[]): NpmLicense[] {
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

/** Writes the licences file under `root`; throws with every problem found, so nothing ships with a gap. */
export function writeLicencesFile(root: string): string {
  const ui = path.join(root, "src/main/webapp/ui");
  const thirdParty = path.join(root, "target/third-party");
  const readRepoFile = (relativePath: string) => readFileSync(path.join(root, relativePath), "utf8");
  const resolveTexts = (sources: TextSource[]) =>
    sources.map((source) => {
      if ("file" in source) return readRepoFile(source.file);
      const comment = firstComment(readRepoFile(source.header));
      if (!comment) throw new Error(`${source.header} has no comment to use as a licence header`);
      return comment;
    });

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
  const vite = withNotices(
    JSON.parse(readFileSync(path.join(ui, "dist/.vite/licenses.json"), "utf8")) as NpmLicense[],
    readBundledNotices(path.join(ui, "dist/.vite/bundled-packages.json")),
  );
  const jarsDirectory = path.join(thirdParty, "jars");

  const components = [
    ...javaComponents(bom, readJars(jarsDirectory, bom), overrides, standardTexts),
    ...npmComponents([...vite.entries, ...copiedPackages(ui, data.copied)], overrides, standardTexts),
    ...vendored,
  ];
  const holderless = ["OFL-1.1"].flatMap((id) => standardText(id, standardTexts));
  const found = [
    ...problems(components, holderless),
    ...unusedOverrides(Object.keys(overrides), components),
    ...staleOverrides(data.overrides, components),
    ...unmatchedJarFolders(jarsDirectory, bom),
    ...vite.unmatched,
  ];
  if (found.length > 0) {
    throw new Error(`Third-party licences: fix these in scripts/third-party/vendored.json:\n  ${found.join("\n  ")}`);
  }
  const output = path.join(ui, "dist/third-party-licenses.txt");
  writeFileSync(output, render(components));
  return `Wrote ${components.length} components to ${path.relative(root, output)}`;
}

if (import.meta.main) {
  try {
    console.log(writeLicencesFile(path.resolve(import.meta.dirname, "..")));
  } catch (error) {
    console.error(error instanceof Error ? error.message : error);
    process.exit(1);
  }
}
