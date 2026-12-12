import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { runInNewContext } from "node:vm";
import { describe, expect, it } from "vitest";

type BreadcrumbElement = {
  attributes: Record<string, string>;
  text: string;
};

function isBreadcrumbElement(value: unknown): value is BreadcrumbElement {
  return typeof value === "object" && value !== null && "attributes" in value && "text" in value;
}

function escapeHtml(value: string): string {
  return value.replace(/[&<>"']/g, (character) => {
    const escaped: Record<string, string> = {
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      '"': "&quot;",
      "'": "&#39;",
    };
    return escaped[character] ?? character;
  });
}

describe("breadcrumb JSP tag", () => {
  it("escapes display names only once, through the EL resolver", () => {
    const markup = readFileSync(resolve(__dirname, "../../../WEB-INF/tags/breadcrumb.tag"), "utf8");
    expect(markup).toContain(`>\${bce.displayname}</span>`);
    expect(markup).not.toMatch(/<c:out[^>]*bce\.displayname/);
  });

  it("passes string IDs and safely displays translated home and ordinary names", () => {
    const elements: Array<BreadcrumbElement> = [
      { attributes: { "data-id": "42", "data-home": "true" }, text: "Stored Home Folder Name" },
      { attributes: { "data-id": "43", "data-home": "false" }, text: "Research <Lab> & Team" },
    ];
    const addedElements: Array<{ tagId: unknown; elementId: unknown; displayName: unknown }> = [];
    const refreshedTags: Array<unknown> = [];
    let breadcrumbDataRemoved = false;
    const jquery = (value: unknown) => {
      if (value === "#breadcrumbTag_test") {
        return {
          children: (selector: string) => {
            expect(selector).toBe(".breadcrumbData");
            return {
              children: (childSelector: string) => {
                expect(childSelector).toBe("span");
                return {
                  each: (callback: (this: BreadcrumbElement) => void) => {
                    elements.forEach((element) => {
                      callback.call(element);
                    });
                  },
                };
              },
              remove: () => {
                breadcrumbDataRemoved = true;
              },
            };
          },
        };
      }
      if (value === "<span>") {
        const span = {
          content: "",
          text(content: string) {
            span.content = content;
            return span;
          },
          html() {
            return escapeHtml(span.content);
          },
        };
        return span;
      }
      if (isBreadcrumbElement(value)) {
        return {
          data: (key: string) =>
            key === "home" ? value.attributes["data-home"] === "true" : Number(value.attributes[`data-${key}`]),
          attr: (name: string) => value.attributes[name],
          text: () => value.text,
        };
      }
      throw new Error(`Unexpected jQuery selector: ${String(value)}`);
    };

    const globalScript = readFileSync(resolve(__dirname, "../../../scripts/global.js"), "utf8");
    const functionStart = globalScript.indexOf("RS.initBreadcrumbTag = function");
    const functionEnd = globalScript.indexOf("\n};", functionStart);
    if (functionStart === -1 || functionEnd === -1) {
      throw new Error("RS.initBreadcrumbTag implementation was not found");
    }
    const initBreadcrumbTag = globalScript.slice(functionStart, functionEnd + "\n};".length);

    runInNewContext(`${initBreadcrumbTag}\nRS.initBreadcrumbTag("test");`, {
      $: jquery,
      RS: {
        msg: (key: string) => {
          expect(key).toBe("legacyjs.core.breadcrumb.home");
          return "Home <Lab> & Team";
        },
        addBreadcrumbElement: (tagId: unknown, elementId: unknown, displayName: unknown) => {
          addedElements.push({ tagId, elementId, displayName });
        },
        refreshBreadcrumbElems: (tagId: unknown) => refreshedTags.push(tagId),
      },
    });

    expect(addedElements).toEqual([
      { tagId: "test", elementId: "42", displayName: "Home &lt;Lab&gt; &amp; Team" },
      { tagId: "test", elementId: "43", displayName: "Research &lt;Lab&gt; &amp; Team" },
    ]);
    expect(refreshedTags).toEqual(["test"]);
    expect(breadcrumbDataRemoved).toBe(true);
  });

  it("initializes workspace breadcrumbs on direct page loads", () => {
    const workspaceScript = readFileSync(resolve(__dirname, "../../../scripts/pages/workspace.js"), "utf8");
    const readyStart = workspaceScript.indexOf("$(document).ready(function () {");
    const initCall = "\n  init();";
    const initEnd = workspaceScript.indexOf(initCall, readyStart) + initCall.length;
    if (readyStart === -1 || initEnd < initCall.length) {
      throw new Error("Workspace document-ready initialization was not found");
    }

    const startupPrefix = `${workspaceScript.slice(readyStart, initEnd)}\n});`;
    const calls: Array<string> = [];
    const documentToken = {};

    runInNewContext(startupPrefix, {
      $: (value: unknown) => {
        expect(value).toBe(documentToken);
        return { ready: (callback: () => void) => callback() };
      },
      document: documentToken,
      init: () => calls.push("workspace"),
      recordId: "42",
      setUpWorkspaceBreadcrumbs: () => calls.push("breadcrumbs"),
      startSearchLinkWait: () => {},
      workspaceSettings: {},
    });

    expect(calls).toEqual(["breadcrumbs", "workspace"]);
  });
});
