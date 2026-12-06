// Checks the repository's Markdown docs:
// - every relative link and image in a tracked *.md file points at a file or
//   directory that exists (anchors and external URLs are not checked);
// - no two ADRs in DevDocs/adr share a number, apart from the pairs that were
//   already cited in code by their duplicated number before this check existed.
// Run from the repository root: `node scripts/check-docs.mjs`. Pure Node, no dependencies.
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join, normalize } from "node:path";

const IGNORED = [
  /(^|\/)bower_components\//,
  /(^|\/)node_modules\//,
  /^src\/main\/webapp\/scripts\/tinymce\//,
  /\/assets\/templates\//, // skill templates hold placeholder links
];

// Duplicates that predate this check. Renumbering would break their citations. Never add to this.
const FROZEN_ADR_DUPLICATES = new Map([
  ["0003", 2],
  ["0004", 2],
  ["0006", 2],
  ["0011", 2],
  ["0012", 3],
]);

const tracked = execFileSync("git", ["ls-files", "-z", "--", "*.md"], { encoding: "utf8" })
  .split("\0")
  .filter((f) => f && !IGNORED.some((re) => re.test(f)));

const problems = [];

const LINK = /!?\[[^\]]*\]\(\s*<?([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)/g;
for (const file of tracked) {
  // Blank out code so its brackets are not read as links; keep newlines so line numbers hold.
  const text = readFileSync(file, "utf8")
    .replace(/```[\s\S]*?```/g, (code) => code.replace(/[^\n]/g, " "))
    .replace(/`[^`\n]*`/g, (code) => " ".repeat(code.length));
  for (const match of text.matchAll(LINK)) {
    const target = match[1];
    if (/^([a-z][a-z0-9+.-]*:|#|\/\/)/i.test(target)) continue;
    const path = decodeURIComponent(target.split("#")[0].split("?")[0]);
    if (!path) continue;
    const resolved = path.startsWith("/") ? normalize(path.slice(1)) : normalize(join(dirname(file), path));
    if (!existsSync(resolved)) {
      const line = text.slice(0, match.index).split("\n").length;
      problems.push(`${file}:${line}: broken link ${target}`);
    }
  }
}

const adrCounts = new Map();
for (const file of tracked.filter((f) => f.startsWith("DevDocs/adr/"))) {
  const number = /^DevDocs\/adr\/(\d{4})-/.exec(file)?.[1];
  if (number) adrCounts.set(number, (adrCounts.get(number) ?? 0) + 1);
}
for (const [number, count] of adrCounts) {
  if (count > (FROZEN_ADR_DUPLICATES.get(number) ?? 1)) {
    const next = String(Math.max(...adrCounts.keys().map(Number)) + 1).padStart(4, "0");
    problems.push(`DevDocs/adr: ${count} ADRs numbered ${number}; number the new one ${next}`);
  }
}

if (problems.length) {
  console.error(problems.join("\n"));
  console.error(`\n${problems.length} documentation problem(s).`);
  process.exit(1);
}
console.log(`Checked ${tracked.length} Markdown files.`);
