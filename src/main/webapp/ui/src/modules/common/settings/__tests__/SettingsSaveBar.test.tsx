import { render, screen } from "@testing-library/react";
import { createRef } from "react";
import { expect, test, vi } from "vitest";
import { SettingsSaveBar } from "../SettingsSaveBar";

test("a failed save of a draft that is also invalid says it failed, offers Show and blocks Save", () => {
  const draft = {
    formId: "form",
    changedSections: ["hours"],
    valid: false,
    pending: false,
    saved: false,
    failed: true,
    discard: vi.fn(),
  };
  render(<SettingsSaveBar drafts={[draft]} lastControl={createRef()} onShow={vi.fn()} />);

  expect(screen.getByRole("status")).toHaveTextContent("common:settingsPage.failed");
  expect(screen.getByRole("button", { name: "common:settingsPage.show" })).toBeEnabled();
  expect(screen.getByRole("button", { name: "common:actions.save" })).toBeDisabled();
});
