import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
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
    { id: 4, globalId: "FL4", name: "Empty", folder: true },
  ],
  "1": [
    { id: 11, globalId: "FL11", name: "Alpha sub", folder: true },
    { id: 12, globalId: "SD12", name: "Alpha doc", folder: false },
  ],
  "2": [{ id: 21, globalId: "SD21", name: "Beta doc", folder: false }],
  "11": [
    { id: 111, globalId: "SD111", name: "Alpha sub doc", folder: false },
    { id: 112, globalId: "SD112", name: "Alpha sub notes", folder: false },
  ],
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
  const user = userEvent.setup();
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

function disclosureFor(name: string) {
  return screen.getByRole("button", { name });
}

async function confirmAlphaDocAndReopen(
  user: ReturnType<typeof userEvent.setup>,
  updateSelected: ReturnType<typeof vi.fn>,
) {
  let dialog = await openPicker(user);
  await user.click(disclosureFor("Alpha"));
  await within(dialog).findByText("Alpha doc");
  await user.click(checkboxFor("Alpha doc"));
  await confirm(user);
  expect(updateSelected).toHaveBeenLastCalledWith(["SD12"]);
  dialog = await openPicker(user);
  return dialog;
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

  test("ticking an unexpanded folder selects it without requesting its children", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);

    await user.click(checkboxFor("Alpha"));
    expect(checkboxFor("Alpha")).toBeChecked();
    expect(countFor("1")).toBe(0);

    await confirm(user);
    expect(screen.getByText("FL1")).toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("ticking a folder with the keyboard keeps focus on its checkbox", async () => {
    const { user } = setup();
    await openPicker(user);

    act(() => checkboxFor("Alpha").focus());
    await user.keyboard(" ");

    expect(checkboxFor("Alpha")).toBeChecked();
    expect(checkboxFor("Alpha")).toHaveFocus();
  });

  test("children of a ticked folder are shown ticked once it is expanded", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);

    await user.click(checkboxFor("Alpha"));
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");

    expect(checkboxFor("Alpha sub")).toBeChecked();
    expect(checkboxFor("Alpha doc")).toBeChecked();
  });

  test("ticking a child marks its parent folder as indeterminate", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);

    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha doc"));

    await waitFor(() => expect(checkboxFor("Alpha")).toHaveAttribute("data-indeterminate", "true"));
  });

  test("ticking an expanded folder replaces an already selected child", async () => {
    const { user, updateSelected } = setup();
    let dialog = await openPicker(user);
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha doc"));
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["SD12"]);

    dialog = await openPicker(user);
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha"));
    await confirm(user);

    expect(screen.getByText("FL1")).toBeInTheDocument();
    expect(screen.queryByText("SD12")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("ticking a collapsed folder replaces a child selected in an earlier session", async () => {
    const { user, updateSelected } = setup();
    await confirmAlphaDocAndReopen(user, updateSelected);
    requestedDirs = [];

    await user.click(checkboxFor("Alpha"));
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
    expect(requestedDirs).toEqual([]);

    act(() => screen.getByRole("button", { name: "FL1" }).focus());
    await user.keyboard("{Backspace}");

    expect(screen.queryByText("FL1")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith([]);
  });

  test("unticking an unexpanded subfolder of a ticked folder removes its child selected in an earlier session", async () => {
    const { user, updateSelected } = setup();
    let dialog = await openPicker(user);
    await user.click(disclosureFor("Alpha"));
    await user.click(await within(dialog).findByText("Alpha sub"));
    await user.click(await within(dialog).findByRole("checkbox", { name: "Alpha sub doc" }));
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["SD111"]);

    dialog = await openPicker(user);
    await user.click(checkboxFor("Alpha"));
    await user.click(disclosureFor("Alpha"));
    await within(dialog).findByText("Alpha sub");
    await user.click(checkboxFor("Alpha sub"));
    await confirm(user);

    expect(updateSelected).toHaveBeenLastCalledWith(["SD12"]);
  });

  test("unticking a child of a ticked folder removes the child's own ID", async () => {
    const { user, updateSelected } = setup();
    const dialog = await confirmAlphaDocAndReopen(user, updateSelected);

    await user.click(checkboxFor("Alpha"));
    await user.click(disclosureFor("Alpha"));
    await within(dialog).findByText("Alpha doc");
    await user.click(checkboxFor("Alpha doc"));
    await confirm(user);

    expect(updateSelected).toHaveBeenLastCalledWith(["FL11"]);
    expect(screen.getByText("FL11")).toBeInTheDocument();
    expect(screen.queryByText("SD12")).not.toBeInTheDocument();
  });

  test("a folder can be expanded with the keyboard to reveal a partial selection", async () => {
    const { user, updateSelected } = setup();
    const dialog = await confirmAlphaDocAndReopen(user, updateSelected);
    expect(disclosureFor("Alpha")).toHaveAttribute("aria-expanded", "false");

    act(() => checkboxFor("Alpha").focus());
    await user.tab();
    expect(disclosureFor("Alpha")).toHaveFocus();
    await user.keyboard("{Enter}");
    await within(dialog).findByText("Alpha doc");

    expect(disclosureFor("Alpha")).toHaveAttribute("aria-expanded", "true");
    expect(checkboxFor("Alpha")).toHaveAttribute("data-indeterminate", "true");
    await expectAccessible(dialog);
  });

  test("unticking a preselected collapsed folder clears the selection", async () => {
    const { user, updateSelected } = setup();
    await openPicker(user);
    await user.click(checkboxFor("Alpha"));
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);

    await openPicker(user);
    expect(checkboxFor("Alpha")).toBeChecked();
    await user.click(checkboxFor("Alpha"));
    expect(checkboxFor("Alpha")).not.toBeChecked();
    await confirm(user);

    expect(screen.queryByText("FL1")).not.toBeInTheDocument();
    expect(updateSelected).toHaveBeenLastCalledWith([]);
  });

  test("a ticked folder stays selected when its parent collapses before its listing arrives", async () => {
    const { user, updateSelected } = setup();
    const dialog = await openPicker(user);
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha sub");
    const release = holdDir("11");

    await user.click(within(dialog).getByText("Alpha sub"));
    await waitFor(() => expect(countFor("11")).toBe(1));
    await user.click(checkboxFor("Alpha sub"));
    await user.click(within(dialog).getByText("Alpha"));
    await waitFor(() => expect(within(dialog).queryByText("Alpha sub")).not.toBeInTheDocument());
    release();
    await user.click(within(dialog).getByText("Alpha"));
    await user.click(await within(dialog).findByText("Alpha sub"));
    await within(dialog).findByText("Alpha sub doc");

    expect(checkboxFor("Alpha sub")).toBeChecked();
    expect(countFor("11")).toBe(1);
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL11"]);
  });

  test("sibling folders ticked while their listings load are both selected", async () => {
    const { user, updateSelected } = setup();
    const dialog = await openPicker(user);
    const releaseAlpha = holdDir("1");
    const releaseBeta = holdDir("2");

    await user.click(within(dialog).getByText("Alpha"));
    await user.click(within(dialog).getByText("Beta"));
    await user.click(checkboxFor("Alpha"));
    await user.click(checkboxFor("Beta"));
    releaseAlpha();
    releaseBeta();
    await within(dialog).findByText("Alpha doc");
    await within(dialog).findByText("Beta doc");

    expect(checkboxFor("Alpha")).toBeChecked();
    expect(checkboxFor("Beta")).toBeChecked();
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1", "FL2"]);
  });

  test("ticking a parent after a child whose listing is still loading selects only the parent", async () => {
    const { user, updateSelected } = setup();
    const dialog = await openPicker(user);
    await user.click(within(dialog).getByText("Alpha"));
    await within(dialog).findByText("Alpha sub");
    const release = holdDir("11");

    await user.click(within(dialog).getByText("Alpha sub"));
    await waitFor(() => expect(countFor("11")).toBe(1));
    await user.click(checkboxFor("Alpha sub"));
    await user.click(checkboxFor("Alpha"));
    release();
    await within(dialog).findByText("Alpha sub doc");

    expect(checkboxFor("Alpha")).toBeChecked();
    expect(checkboxFor("Alpha sub")).toBeChecked();
    expect(checkboxFor("Alpha sub doc")).toBeChecked();
    await confirm(user);
    expect(updateSelected).toHaveBeenLastCalledWith(["FL1"]);
  });

  test("an empty folder's name becomes plain text and focus moves to its checkbox", async () => {
    const { user } = setup();
    await openPicker(user);

    act(() => disclosureFor("Empty").focus());
    await user.keyboard("{Enter}");

    await waitFor(() => expect(screen.queryByRole("button", { name: "Empty" })).not.toBeInTheDocument());
    expect(screen.getByText("Empty")).toBeInTheDocument();
    expect(checkboxFor("Empty")).toHaveFocus();
  });

  test("a failed folder listing can be retried by expanding again", async () => {
    const restoreConsole = silenceConsole(["error"], ["Failed to load folder contents"]);
    try {
      const { user } = setup();
      const dialog = await openPicker(user);

      dirControls["2"] = { fail: true };
      await user.click(disclosureFor("Beta"));
      await waitFor(() => expect(countFor("2")).toBe(1));
      await waitFor(() => expect(disclosureFor("Beta")).toHaveAttribute("aria-expanded", "false"));
      await user.click(disclosureFor("Beta"));
      await within(dialog).findByText("Beta doc");
      expect(countFor("2")).toBe(2);
    } finally {
      restoreConsole();
    }
  });
});
