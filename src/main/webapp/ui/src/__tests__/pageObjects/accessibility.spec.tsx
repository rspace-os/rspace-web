import axe from "axe-core";
import { afterEach, describe, expect, test } from "vitest";
import { expectNoAxeViolations } from "./accessibility";

function unnamedButton(): HTMLButtonElement {
  const button = document.createElement("button");
  button.type = "button";
  document.body.append(button);
  return button;
}

describe("expectNoAxeViolations", () => {
  afterEach(() => {
    document.body.replaceChildren();
  });

  test("sees a name set through the reflected ariaLabel property", async () => {
    unnamedButton().ariaLabel = "Save";
    await expectNoAxeViolations();
  });

  test("still reports a control without a name", async () => {
    unnamedButton();
    await expect(expectNoAxeViolations()).rejects.toThrow(/button-name/);
  });

  test("leaves axe's element-reflection configuration as it found it", async () => {
    unnamedButton().ariaLabel = "Save";
    await expectNoAxeViolations();
    const { ariaAttrs } = axe.utils.getStandards();
    expect(ariaAttrs["aria-labelledby"]).toHaveProperty("prop", "ariaLabelledByElements");
    expect(ariaAttrs["aria-activedescendant"]).toHaveProperty("prop", "ariaActiveDescendantElement");
  });
});
