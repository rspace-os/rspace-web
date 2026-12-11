import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { runLegacyScript } from "@/__tests__/helpers/runLegacyScript";

type SketchDialog = {
  loadTemplates: () => void;
  deleteSelectedTemplates: () => void;
  calculateNextIndex: () => number;
};
type JQuery = { fn: { ready: unknown } };

const scripts = resolve(__dirname, "../../../../scripts");
let sketchDialog: SketchDialog;

async function loadTemplatePreviews(count: number): Promise<HTMLInputElement[]> {
  sketchDialog.loadTemplates();
  await vi.waitFor(() => expect(document.querySelectorAll("input[name=template-input]")).toHaveLength(count));
  return Array.from(document.querySelectorAll<HTMLInputElement>("input[name=template-input]"));
}

describe("sketch templates", () => {
  beforeAll(() => {
    runLegacyScript(readFileSync(resolve(scripts, "bower_components/jquery/dist/jquery.min.js"), "utf8"));
    runLegacyScript('var Zwibbler = { createPreview: function () { return document.createElement("canvas"); } };');
    const jquery = runLegacyScript("$") as JQuery;
    const ready = jquery.fn.ready;
    jquery.fn.ready = () => jquery;
    runLegacyScript(readFileSync(resolve(scripts, "externalTinymcePlugins/sketch/js/main.js"), "utf8"));
    jquery.fn.ready = ready;
    sketchDialog = runLegacyScript("sketchDialog") as SketchDialog;
  });

  beforeEach(() => {
    localStorage.clear();
    document.body.innerHTML = '<div id="template-editorSketch"></div>';
  });

  it("deletes the stored template whose preview was selected", async () => {
    localStorage.setItem("template-7", "seven");
    localStorage.setItem("template-10", "ten");
    const checkboxes = await loadTemplatePreviews(2);
    const ten = checkboxes.find((box) => box.id === "template-10");
    if (!ten) throw new Error("no preview rendered for template-10");

    ten.checked = true;
    sketchDialog.deleteSelectedTemplates();

    expect(localStorage.getItem("template-10")).toBeNull();
    expect(localStorage.getItem("template-7")).toBe("seven");
    expect(document.getElementById("div-10")).toBeNull();
    expect(document.getElementById("div-7")).toBeInTheDocument();
  });

  it("numbers a new template after the highest stored one", () => {
    localStorage.setItem("template-10", "ten");
    localStorage.setItem("template-7", "seven");
    localStorage.setItem("template-other", "not a template index");
    expect(sketchDialog.calculateNextIndex()).toBe(11);
  });
});
