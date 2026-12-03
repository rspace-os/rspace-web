import { describe, expect, it, vi } from "vitest";
import { type AlertEntry, createTableListAlertsStore, type TableListAlertsView } from "../tableListAlertsStore";

function fakeView(label = "fake") {
  return {
    label,
    dismiss: vi.fn((_id: string, commit: () => void) => commit()),
    undoFailed: vi.fn((_entry: AlertEntry, change: () => void) => change()),
    undone: vi.fn((_entry: AlertEntry, change: () => void) => change()),
  } satisfies TableListAlertsView;
}

const ids = (store: ReturnType<typeof createTableListAlertsStore>) => store.getState().entries.map(({ id }) => id);

describe("tableListAlertsStore", () => {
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
    expect(view.undone).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: "a" }), expect.any(Function));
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

  it("marks a failed undo and hands focus to the attached view", async () => {
    const store = createTableListAlertsStore();
    const view = fakeView();
    store.getState().attach("table", view);
    store.getState().push({
      id: "a",
      message: "A",
      undo: { run: () => Promise.reject(new Error("slot taken")), describeError: () => "Slot taken" },
    });

    await store.getState().undo("a");

    expect(store.getState().entries).toEqual([
      expect.objectContaining({ id: "a", status: "failed", failure: "Slot taken" }),
    ]);
    expect(view.undoFailed).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: "a" }), expect.any(Function));
    expect(view.undone).not.toHaveBeenCalled();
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
    expect(second.undone).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: "a" }), expect.any(Function));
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
});
