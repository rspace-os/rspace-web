import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent, { PointerEventsCheckLevel } from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { server } from "@/__tests__/mswServer";
import FilePicker from "../FilePicker";

const listings: Record<string, Array<object>> = {
  "/": [
    { id: 1, globalId: "FL1", name: "Alpha", folder: true },
    { id: 2, globalId: "FL2", name: "Beta", folder: true },
    { id: 3, globalId: "SD3", name: "Root doc", folder: false },
  ],
  "1": [
    { id: 11, globalId: "FL11", name: "Alpha sub", folder: true },
    { id: 12, globalId: "SD12", name: "Alpha doc", folder: false },
  ],
  "2": [{ id: 21, globalId: "SD21", name: "Beta doc", folder: false }],
  "11": [],
};

let requestedDirs: Array<string>;
const countFor = (dir: string) => requestedDirs.filter((d) => d === dir).length;

/*
 * Responses for a directory are delayed until `release` is called, or fail
 * with a server error when `fail` is set.
 */
type DirControl = { gate?: Promise<void>; fail?: boolean };
let dirControls: Record<string, DirControl>;

function holdDir(dir: string): () => void {
  let release = () => {};
  dirControls[dir] = {
    gate: new Promise<void>((resolve) => {
      release = resolve;
    }),
  };
  return () => release();
}

beforeEach(() => {
  requestedDirs = [];
  dirControls = {};
  server.use(
    http.get("/fileTree/ajax/files", async ({ request }) => {
      const dir = new URL(request.url).searchParams.get("dir") ?? "";
      requestedDirs.push(dir);
      const control = dirControls[dir];
      if (control?.fail) {
        control.fail = false;
        return new HttpResponse(null, { status: 500 });
      }
      await control?.gate;
      return HttpResponse.json({ ajaxReturnObject: { data: listings[dir] ?? [] } });
    }),
  );
});

function setup() {
  const user = userEvent.setup({ pointerEventsCheck: PointerEventsCheckLevel.Never });
  const updateSelected = vi.fn();
  render(<FilePicker term={[]} updateSelected={updateSelected} />);
  return { user, updateSelected };
}

async function openPicker(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "workspace:toolbar.filePicker.openPicker" }));
  const dialog = await screen.findByRole("dialog");
  await within(dialog).findByText("Alpha");
  return dialog;
}

async function confirm(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "common:actions.confirm" }));
  await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
}

function checkboxFor(name: string) {
  return screen.getByRole("checkbox", { name });
}

function confirmButton() {
  return screen.getByRole("button", { name: "common:actions.confirm" });
}

describe("FilePicker", () => {
  test("opening the picker requests only the root listing", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);
    expect(requestedDirs).toEqual(["/"]);
    await expectAccessible(dialog);

    await user.click(within(dialog).getByText("Beta"));
    await within(dialog).findByText("Beta doc");
    expect(requestedDirs).toEqual(["/", "2"]);
  });

  test("expanding a folder requests its children once", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);

    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha sub");
    await user.click(within(dialog).getByText("Alpha"));
    await waitFor(() => expect(within(dialog).queryByText("Alpha sub")).not.toBeInTheDocument());
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha sub");

    expect(countFor("1")).toBe(1);
    expect(countFor("11")).toBe(0);
  });

  test("selecting an unexpanded folder selects it after loading its children", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);

    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
    expect(countFor("1")).toBe(1);

    await confirm(user);
    expect(screen.getByText("FL1")).toBeInTheDocument();
    expect(screen.queryByText("SD12")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("ticking a child marks its parent folder as indeterminate", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);

    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha doc"));

    await waitFor(() => expect(checkboxFor("Alpha")).toHaveAttribute("data-indeterminate", "true"));
  });

  test("selecting a collapsed folder replaces an already selected child", async () => {
    const { user, updateSelected } = setup();
    const dialog = await openPicker(user);
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha doc"));
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["SD12"]);

    await openPicker(user);
    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
    await confirm(user);

    expect(screen.getByText("FL1")).toBeInTheDocument();
    expect(screen.queryByText("SD12")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("unticking a preselected collapsed folder clears the selection", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);
    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);

    await openPicker(user);
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).not.toBeChecked());
    await confirm(user);

    expect(screen.queryByText("FL1")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith([]);
  });

  test("Confirm waits for a ticked folder's children to load", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);
    const release = holdDir("1");

    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(confirmButton()).toBeDisabled());
    await user.click(confirmButton());
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "common:actions.cancel" })).toBeEnabled();

    release();
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
    await confirm(user);

    expect(screen.getByText("FL1")).toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("a selection still loading when the dialog is cancelled is discarded", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);
    const release = holdDir("1");

    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(confirmButton()).toBeDisabled());
    await user.click(screen.getByRole("button", { name: "common:actions.cancel" }));
    release();
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

    await openPicker(user);
    expect(confirmButton()).toBeEnabled();
    await confirm(user);

    expect(screen.queryByText("FL1")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith([]);
  });

  test("clicking a loading folder's checkbox again selects it only once", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);
    const release = holdDir("1");

    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).toBeDisabled());
    await user.click(checkboxFor("Alpha"));
    release();
    await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());

    await user.click(checkboxFor("Alpha"));
    await waitFor(() => expect(checkboxFor("Alpha")).not.toBeChecked());
    await confirm(user);

    expect(countFor("1")).toBe(1);
    expect(screen.queryByText("FL1")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith([]);
  });

  test("a failed folder listing can be retried by ticking or expanding again", async () => {
    const restoreConsole = silenceConsole(["error"], ["Failed to load folder contents"]);
    try {
      const { user, updateSelected } = setup();
      await openPicker(user);

      dirControls["1"] = { fail: true };
      await user.click(checkboxFor("Alpha"));
      await waitFor(() => expect(countFor("1")).toBe(1));
      await waitFor(() => expect(checkboxFor("Alpha")).toBeEnabled());
      expect(checkboxFor("Alpha")).not.toBeChecked();
      expect(confirmButton()).toBeEnabled();

      await user.click(checkboxFor("Alpha"));
      await waitFor(() => expect(checkboxFor("Alpha")).toBeChecked());
      await confirm(user);
      expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);

      dirControls["2"] = { fail: true };
      await openPicker(user);
      await user.click(screen.getByText("Beta"));
      await waitFor(() => expect(countFor("2")).toBe(1));
      await user.click(screen.getByText("Beta"));
      await screen.findByText("Beta doc");
      expect(countFor("2")).toBe(2);
    } finally {
      restoreConsole();
    }
  });
});
