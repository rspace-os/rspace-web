// Checks the repository's Markdown docs:
// - every relative link, image and link reference definition in a tracked *.md
//   file points at a file or directory that exists (anchors and external URLs are
//   not checked; examples inside code blocks are ignored);
// - no two ADRs in DevDocs/adr share a number, apart from the pairs that were
//   already cited in code by their duplicated number before this check existed.
// Run from the repository root: `node scripts/check-docs.mjs`.
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join, normalize } from "node:path";
import { pathToFileURL } from "node:url";
import { fromMarkdown } from "mdast-util-from-markdown";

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

const LINK_NODES = new Set(["link", "image", "definition"]);

/** Returns "file:line: broken link target" for each relative link in `markdown` whose target `exists` rejects. */
export function brokenLinks(file, markdown, exists = existsSync) {
  const problems = [];
  const visit = (node) => {
    if (LINK_NODES.has(node.type)) {
      const resolved = localPath(file, node.url);
      if (resolved && !exists(resolved)) {
        problems.push(`${file}:${node.position.start.line}: broken link ${node.url}`);
      }
    }
    for (const child of node.children ?? []) visit(child);
  };
  visit(fromMarkdown(markdown));
  return problems;
}

function localPath(file, url) {
  if (!url || /^([a-z][a-z0-9+.-]*:|#|\/\/)/i.test(url)) return null;
  const path = safeDecode(url.split("#")[0].split("?")[0]);
  if (!path) return null;
  return path.startsWith("/") ? normalize(path.slice(1)) : normalize(join(dirname(file), path));
}

function safeDecode(text) {
  try {
    return decodeURIComponent(text);
  } catch {
    return text;
  }
}

/** Returns a problem for each ADR number used more often than FROZEN_ADR_DUPLICATES allows. */
export function duplicateAdrNumbers(files) {
  const counts = new Map();
  for (const file of files) {
    const number = /^DevDocs\/adr\/(\d{4})-/.exec(file)?.[1];
    if (number) counts.set(number, (counts.get(number) ?? 0) + 1);
  }
  const next = String(Math.max(0, ...[...counts.keys()].map(Number)) + 1).padStart(4, "0");
  return [...counts]
    .filter(([number, count]) => count > (FROZEN_ADR_DUPLICATES.get(number) ?? 1))
    .map(([number, count]) => `DevDocs/adr: ${count} ADRs numbered ${number}; number the new one ${next}`);
}

function main() {
  const tracked = execFileSync("git", ["ls-files", "-z", "--", "*.md"], { encoding: "utf8" })
    .split("\0")
    .filter((f) => f && !IGNORED.some((re) => re.test(f)));
  const problems = [
    ...tracked.flatMap((file) => brokenLinks(file, readFileSync(file, "utf8"))),
    ...duplicateAdrNumbers(tracked),
  ];
  if (problems.length) {
    console.error(problems.join("\n"));
    console.error(`\n${problems.length} documentation problem(s).`);
    process.exit(1);
  }
  console.log(`Checked ${tracked.length} Markdown files.`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
