import { afterEach, describe, expect, it, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import type { AlertEntry } from "@/modules/common/table-list/alertTypes";
import { createTableListAlertsStore, type TableListAlertsView } from "../tableListAlertsStore";

function fakeView(label = "fake") {
  return {
    label,
    armPush: vi.fn<(entry: AlertEntry) => void>(),
    dismiss: vi.fn((_id: string, commit: () => void) => commit()),
    commit: vi.fn((change: () => void) => change()),
    undoFailed: vi.fn<(entry: AlertEntry) => void>(),
    undone: vi.fn<(entry: AlertEntry) => void>(),
  } satisfies TableListAlertsView;
}

const ids = (store: ReturnType<typeof createTableListAlertsStore>) => store.getState().entries.map(({ id }) => id);

let restoreConsole: (() => void) | undefined;
afterEach(() => {
  restoreConsole?.();
  restoreConsole = undefined;
});

describe("tableListAlertsStore", () => {
  it("ignores an empty push, puts a batch newest first and replaces entries by id with new render keys", () => {
    const store = createTableListAlertsStore();
    const { push } = store.getState();

    push();
    expect(store.getState().entries).toEqual([]);

    push({ id: "a", message: "A" }, { id: "b", message: "B" });
    expect(ids(store)).toEqual(["b", "a"]);
    const [b, a] = store.getState().entries;
    expect(a.renderKey).toBeLessThan(b.renderKey);
    expect(a).toMatchObject({ status: "idle", presented: false });

    push({ id: "a", message: "A again" });
    expect(ids(store)).toEqual(["a", "b"]);
    expect(store.getState().entries[0].renderKey).toBeGreaterThan(b.renderKey);
  });

  it("arms the attached view for the newest entry before publishing it", () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    view.armPush.mockImplementation((entry) => {
      expect(store.getState().entries.some(({ renderKey }) => renderKey === entry.renderKey)).toBe(false);
    });

    store.getState().push({ id: "a", message: "A" }, { id: "b", message: "B" });

    expect(view.armPush).toHaveBeenCalledExactlyOnceWith(store.getState().entries[0]);
  });

  it("dismisses without a view, and through the attached one", () => {
    const store = createTableListAlertsStore();
    store.getState().push({ id: "a", message: "A" }, { id: "b", message: "B" });

    store.getState().dismiss("a");
    expect(ids(store)).toEqual(["b"]);

    const view = fakeView();
    store.getState().attach("table", view);
    store.getState().dismiss("b");
    expect(view.dismiss).toHaveBeenCalledWith("b", expect.any(Function));
    expect(store.getState().entries).toEqual([]);
  });

  it("removes an undone alert and hands focus to the view", async () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    const run = Promise.withResolvers<void>();
    store.getState().push({ id: "a", message: "A", undo: { run: () => run.promise, focusRowId: "row" } });

    const undoing = store.getState().undo("a");
    expect(store.getState().entries[0].status).toBe("undoing");
    run.resolve();
    await undoing;

    expect(store.getState().entries).toEqual([]);
    expect(view.commit).toHaveBeenCalledOnce();
    expect(view.undone).toHaveBeenCalledWith(expect.objectContaining({ id: "a" }));
  });

  it("marks a failed undo with the described error and focuses it", async () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    store.getState().push({
      id: "a",
      message: "A",
      undo: {
        run: () => Promise.reject(new Error("slot taken")),
        describeError: (error) => `Could not undo: ${(error as Error).message}`,
      },
    });

    await store.getState().undo("a");

    expect(store.getState().entries[0]).toMatchObject({ status: "failed", failure: "Could not undo: slot taken" });
    expect(view.undoFailed).toHaveBeenCalledWith(expect.objectContaining({ id: "a" }));
  });

  it("falls back to the default message when describeError throws", async () => {
    const store = createTableListAlertsStore();
    store.getState().push({
      id: "a",
      message: "A",
      undo: {
        run: () => Promise.reject(new Error("slot taken")),
        describeError: () => {
          throw new Error("broken describer");
        },
      },
    });

    await store.getState().undo("a");

    expect(store.getState().entries[0]).toMatchObject({ status: "failed", failure: undefined });
  });

  it("does the focus work in the current view when the same table re-attached during the undo", async () => {
    const store = createTableListAlertsStore();
    const first = fakeView();
    const second = fakeView();
    store.getState().attach("table", first);
    const run = Promise.withResolvers<void>();
    store.getState().push({ id: "a", message: "A", undo: { run: () => run.promise } });

    const undoing = store.getState().undo("a");
    store.getState().detach("table", first);
    store.getState().attach("table", second);
    run.resolve();
    await undoing;

    expect(store.getState().entries).toEqual([]);
    expect(first.undone).not.toHaveBeenCalled();
    expect(second.commit).toHaveBeenCalledOnce();
    expect(second.undone).toHaveBeenCalledWith(expect.objectContaining({ id: "a" }));
  });

  it("keeps a replacement pushed during an undo and takes no focus", async () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    const run = Promise.withResolvers<void>();
    store.getState().push({ id: "a", message: "A", undo: { run: () => run.promise } });

    const undoing = store.getState().undo("a");
    store.getState().push({ id: "a", message: "Replacement" });
    run.resolve();
    await undoing;

    expect(store.getState().entries).toEqual([expect.objectContaining({ message: "Replacement", status: "idle" })]);
    expect(view.commit).not.toHaveBeenCalled();
    expect(view.undone).not.toHaveBeenCalled();
  });

  it("applies an undo that finishes after its view detached, without focus work", async () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    const run = Promise.withResolvers<void>();
    store.getState().push({ id: "a", message: "A", undo: { run: () => run.promise } });

    const undoing = store.getState().undo("a");
    store.getState().detach("table", view);
    run.resolve();
    await undoing;

    expect(store.getState().entries).toEqual([]);
    expect(view.commit).not.toHaveBeenCalled();
    expect(view.undone).not.toHaveBeenCalled();
  });

  it("detaches only the attachment that is current", () => {
    const store = createTableListAlertsStore();
    const first = fakeView();
    const second = fakeView();
    store.getState().attach("table", first);
    store.getState().detach("table", first);
    store.getState().attach("table", second);

    store.getState().detach("table", first);
    expect(store.getState().attachedTo).toBe("table");

    store.getState().detach("table", second);
    expect(store.getState().attachedTo).toBeNull();
  });

  it("reports a second table and keeps the first attached", () => {
    restoreConsole = silenceConsole(["error"], [/already shows/]);
    const consoleError = console.error;
    const error = vi.mocked(consoleError);
    const store = createTableListAlertsStore();
    const first = fakeView('"records" (First)');

    expect(store.getState().attach("first", first)).toBe(true);
    expect(store.getState().attach("second", fakeView('"records" (Second)'))).toBe(false);

    expect(error).toHaveBeenCalledExactlyOnceWith(expect.stringMatching(/\(Second\).*\(First\) already shows/));
    expect(store.getState().attachedTo).toBe("first");
    store.getState().push({ id: "a", message: "A" });
    expect(first.armPush).toHaveBeenCalledOnce();
  });

  it("marks entries presented, keeps them for the same table and drops them for a different one", () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("first", view);
    store.getState().push({ id: "shown", message: "Shown" });
    store.getState().push({ id: "pending", message: "Pending" });
    const shown = store.getState().entries[1];

    store.getState().markPresented([shown.renderKey]);
    expect(store.getState().entries.map(({ presented }) => presented)).toEqual([false, true]);

    const again = fakeView();
    store.getState().detach("first", view);
    store.getState().attach("first", again);
    expect(ids(store)).toEqual(["pending", "shown"]);

    store.getState().detach("first", again);
    store.getState().attach("second", fakeView());
    expect(ids(store)).toEqual(["pending"]);
  });
});
