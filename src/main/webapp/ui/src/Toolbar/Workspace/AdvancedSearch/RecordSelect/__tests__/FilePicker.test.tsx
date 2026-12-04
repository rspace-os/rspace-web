import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test, vi } from "vitest";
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

beforeEach(() => {
  requestedDirs = [];
  server.use(
    http.get("/fileTree/ajax/files", ({ request }) => {
      const dir = new URL(request.url).searchParams.get("dir") ?? "";
      requestedDirs.push(dir);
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

describe("FilePicker", () => {
  test("opening the picker requests only the root listing", async () => {
    const { user } = setup();
    const dialog = await openPicker(user);

    await user.click(within(dialog).getByText("Beta"));
    await within(dialog).findByText("Beta doc");

    expect(requestedDirs).toEqual(["/", "2"]);
    // @ts-expect-error toBeAccessible is from @sa11y/vitest
    await expect(dialog).toBeAccessible();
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
});
