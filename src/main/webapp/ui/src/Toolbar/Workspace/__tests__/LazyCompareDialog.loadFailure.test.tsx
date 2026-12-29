import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, onTestFinished, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import i18n from "../../../modules/common/i18n";
import LazyCompareDialog from "../LazyCompareDialog";

vi.mock("../CompareDialog", () => {
  throw new Error("Failed to fetch dynamically imported module");
});

describe("LazyCompareDialog", () => {
  test("shows an error when the dialog module fails to load and leaves the rest of the toolbar usable", async () => {
    onTestFinished(
      silenceConsole(
        ["error"],
        [/Failed to fetch dynamically imported module|error when mocking a module|The above error occurred/],
      ),
    );
    const user = userEvent.setup();
    const onOtherControl = vi.fn();
    render(
      <>
        <button type="button" onClick={onOtherControl}>
          {"Other toolbar control"}
        </button>
        <LazyCompareDialog />
      </>,
    );

    act(() => {
      window.dispatchEvent(new CustomEvent("OPEN_COMPARE_DIALOG", { detail: { ids: ["1", "2"] } }));
    });

    expect(await screen.findByText(i18n.t("workspace:toolbar.workspaceToolbar.featureLoadFailed"))).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Other toolbar control" }));
    expect(onOtherControl).toHaveBeenCalledOnce();
  });
});
