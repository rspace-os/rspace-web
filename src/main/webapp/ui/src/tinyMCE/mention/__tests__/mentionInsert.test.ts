import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import { describe, expect, it } from "vitest";
import { legacyMsg } from "@/__tests__/helpers/legacyI18n";

// See mentionSource.test.ts for why this resolves from the file, not process.cwd().
const __dirname = dirname(fileURLToPath(import.meta.url));

type MentionItem = { role: string; username: string; fullname: string };
type PostCall = { url: string; data: unknown };

/** Loads the editor config with a document page whose header shows `title` and posts into `posts`. */
function loadInsert(title: string): { insert: (item: MentionItem) => string; posts: PostCall[] } {
  const posts: PostCall[] = [];
  const text: Record<string, string> = {
    ".rs-global-id a:not(.recordInfoIcon)": "SD12",
    "#recordNameInHeader": title,
  };
  const jq = Object.assign((selector: string) => ({ text: () => text[selector] ?? "" }), {
    post: (url: string, data: unknown) => {
      posts.push({ url, data });
      return { fail: () => {} };
    },
  });
  const sandbox: Record<string, unknown> = {
    RS: { msg: legacyMsg },
    tinymce: { PluginManager: { add: () => {} } },
    $: jq,
    window: {},
    document: { querySelector: () => null },
    console,
  };
  runInNewContext(
    readFileSync(resolve(__dirname, "../../../../../scripts/pages/workspace/editor/tinymce5_configuration.js"), "utf8"),
    sandbox,
  );
  const setup = sandbox.tinymcesetup as { mentions: { insert: (item: MentionItem) => string } };
  return { insert: setup.mentions.insert, posts };
}

/** What the server reads from the request body, decoded the way a form post is. */
function formParams(data: unknown): URLSearchParams {
  if (typeof data === "string") return new URLSearchParams(data);
  return new URLSearchParams(Object.entries(data as Record<string, string | number>).map(([k, v]) => [k, String(v)]));
}

describe("mention insert", () => {
  it("sends a document title containing query characters intact", () => {
    const { insert, posts } = loadInsert("A&B=Wrong +50% #1");

    insert({ role: "ROLE_USER", username: "user2b", fullname: "User Two" });

    expect(posts).toHaveLength(1);
    expect(posts[0].url).toBe("/messaging/ajax/createMention");
    const params = formParams(posts[0].data);
    expect(params.get("optionalMessage")).toBe(
      legacyMsg("legacyjs.tinymce.mentionMessage", "A&B=Wrong +50% #1", "SD12"),
    );
    expect(params.get("recipientnames")).toBe("user2b");
    expect(params.get("userRole")).toBe("ROLE_USER");
    expect(params.get("messageType")).toBe("SIMPLE_MESSAGE");
    expect(params.get("targetFinderPolicy")).toBe("ALL");
    expect(params.get("recordId")).toBe("12");
  });
});
