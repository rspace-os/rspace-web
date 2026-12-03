import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createInstance } from "i18next";
import ICU from "i18next-icu";
import { type ReactNode, StrictMode, useState } from "react";
import { flushSync } from "react-dom";
import { I18nextProvider } from "react-i18next";
import { afterEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { renderWithRealI18n } from "@/__tests__/helpers/realI18n";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import commonEnglish from "@/modules/common/i18n/locales/en-US/common.json";
import {
  createTableListAlertsStore,
  type TableListAlertsStore,
  useCreateTableListAlertsStore,
} from "@/modules/common/stores/tableListAlertsStore";
import { TableList, type TableListAlert, type TableListProps, useTableListAlerts } from "../TableList";
import { createTableListPageRegistry, TableListPageRegistryContext } from "../TableListPageRegistry";
import { config, emptyFilters, records, type TestRecord } from "./fixtures/tableList";
import examplesEnglish from "./i18n/tableListExamples.json";

function RowActions({
  row,
  onRemove,
  onRestore,
  failUndo,
  refetched,
}: {
  row: TestRecord;
  onRemove: (id: string) => void;
  onRestore: (id: string) => void;
  failUndo: boolean;
  /** Settles when the simulated refetch drops the row, so a test decides when that happens. */
  refetched: Promise<void>;
}) {
  const alerts = useTableListAlerts();
  const removed = (id: string, title: string): TableListAlert => ({
    id: `removed-${id}`,
    message: `Removed ${title}.`,
    undo: {
      run: async () => {
        if (failUndo) throw new Error("slot taken");
        onRestore(id);
      },
      focusRowId: id,
      describeError: (error) => `Could not restore ${title}: ${(error as Error).message}`,
    },
  });
  return (
    <>
      <button
        type="button"
        onClick={() => {
          onRemove(row.id);
          alerts.push(removed(row.id, row.title));
        }}
      >
        {`Remove ${row.title}`}
      </button>
      <button
        type="button"
        onClick={() => {
          alerts.push(removed(row.id, row.title));
          void refetched.then(() => onRemove(row.id));
        }}
      >
        {`Remove ${row.title} after a refetch`}
      </button>
      <button
        type="button"
        onClick={() => {
          alerts.dismiss("first");
          alerts.push({ id: "replacement", message: "Replacement change." });
        }}
      >
        {`Replace the first change for ${row.title}`}
      </button>
      <button
        type="button"
        onClick={() =>
          alerts.push(
            { id: "first", message: "First change." },
            { id: "second", message: "Second change.", tone: "success" },
          )
        }
      >
        {`Report two changes for ${row.title}`}
      </button>
    </>
  );
}

function Harness({
  failUndo = false,
  refetched = Promise.resolve(),
  restores = true,
  persistenceIdentity,
}: {
  failUndo?: boolean;
  refetched?: Promise<void>;
  /** Whether an undo brings its row back. */
  restores?: boolean;
  persistenceIdentity?: TableListProps<TestRecord>["persistenceIdentity"];
}) {
  const [removedIds, setRemovedIds] = useState<ReadonlySet<string>>(new Set());
  return (
    <TableList
      config={config}
      persistenceIdentity={persistenceIdentity}
      rows={records.filter(({ id }) => !removedIds.has(id))}
      getRowId={(row) => row.id}
      presentations={{ table: "all", cards: false }}
      features={{
        filtering: { value: emptyFilters, onChange: () => undefined },
        sorting: false,
        pagination: false,
        columns: false,
      }}
      rowActions={{
        id: "actions",
        label: "Actions",
        renderCell: ({ row }) => (
          <RowActions
            row={row}
            failUndo={failUndo}
            refetched={refetched}
            onRemove={(id) => setRemovedIds((current) => new Set(current).add(id))}
            onRestore={(id) =>
              restores &&
              setRemovedIds((current) => {
                const next = new Set(current);
                next.delete(id);
                return next;
              })
            }
          />
        ),
        renderInteraction: () => null,
      }}
    />
  );
}

/** A table that pushes from its row actions, optionally nesting another table in its one row. */
function PushingTable({
  name,
  alertsStore,
  rows = records,
  filtering = false,
  nested,
  nestedFirst = false,
  undoable = false,
}: {
  name: string;
  alertsStore?: TableListAlertsStore;
  rows?: readonly TestRecord[];
  filtering?: boolean;
  nested?: ReactNode;
  /** Renders the nested table before the row's own button. */
  nestedFirst?: boolean;
  /** Gives the pushed alerts an Undo that returns focus to the row. */
  undoable?: boolean;
}) {
  return (
    <TableList
      alertsStore={alertsStore}
      config={config}
      rows={rows}
      getRowId={(row) => row.id}
      presentations={{ table: "all", cards: false }}
      features={{
        filtering: filtering ? { value: emptyFilters, onChange: () => undefined } : false,
        sorting: false,
        pagination: false,
        columns: false,
      }}
      rowActions={{
        id: "actions",
        label: "Actions",
        renderCell: ({ row }) => (
          <>
            {nestedFirst ? nested : null}
            <ReportButton name={name} row={row} undoable={undoable} />
            {nestedFirst ? null : nested}
          </>
        ),
        renderInteraction: () => null,
      }}
    />
  );
}

function ReportButton({ name, row, undoable }: { name: string; row: TestRecord; undoable: boolean }) {
  const alerts = useTableListAlerts();
  return (
    <button
      type="button"
      onClick={() =>
        alerts.push({
          id: `${name}-${row.id}`,
          message: `${name} changed ${row.title}.`,
          ...(undoable ? { undo: { run: async () => undefined, focusRowId: row.id } } : {}),
        })
      }
    >
      {`Report ${row.title} to ${name}`}
    </button>
  );
}

/** Records the alert regions' contents when this probe commits, right after the tables before it. */
function RegionProbe({ seen }: { seen: string[] }) {
  return (
    <span
      ref={(node) => {
        if (!node) return;
        for (const region of document.querySelectorAll("[data-table-list] [aria-live]")) seen.push(region.innerHTML);
      }}
    />
  );
}

function storeWith(...alerts: TableListAlert[]) {
  const store = createTableListAlertsStore();
  store.getState().push(...alerts);
  return store;
}

let restoreConsole: (() => void) | undefined;
afterEach(() => {
  vi.useRealTimers();
  restoreConsole?.();
  restoreConsole = undefined;
});

function alertList() {
  return screen.getByRole("list", { name: "common:tableList.alerts.label" });
}

describe("TableList row actions", () => {
  it("keeps row-action cells mounted across refetches, even with an inline getRowId", async () => {
    const user = userEvent.setup();
    const rowActions = {
      id: "actions",
      label: "Actions",
      renderCell: ({ row }: { row: TestRecord }) => <input aria-label={`Note for ${row.title}`} />,
      renderInteraction: () => null,
    };
    const table = (rows: readonly TestRecord[]) => (
      <TableList
        config={config}
        rows={rows}
        getRowId={(row) => row.id}
        presentations={{ table: "all", cards: false }}
        features={{ filtering: false, sorting: false, pagination: false, columns: false }}
        rowActions={rowActions}
      />
    );
    const { rerender } = render(table(records));
    await user.type(screen.getByRole("textbox", { name: "Note for Alpha" }), "open menu");

    // A refetch hands the table a new rows array; a re-mounted cell would lose the input's state.
    rerender(table(records.map((record) => ({ ...record }))));

    expect(screen.getByRole("textbox", { name: "Note for Alpha" })).toHaveValue("open menu");
  });
});

describe("TableList alerts", () => {
  it("shows several alerts from one action, newest first, without taking focus, and replaces them when repeated", async () => {
    const user = userEvent.setup();
    render(<Harness />);

    const report = screen.getByRole("button", { name: "Report two changes for Alpha" });
    await user.click(report);

    const items = within(alertList()).getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toEqual([
      expect.stringContaining("Second change."),
      expect.stringContaining("First change."),
    ]);
    expect(report).toHaveFocus();

    const before = within(alertList()).getByRole("listitem", { name: "Second change." });
    await user.click(screen.getByRole("button", { name: "Report two changes for Beta" }));

    const after = within(alertList()).getByRole("listitem", { name: "Second change." });
    expect(after).not.toBe(before);
    expect(within(alertList()).getAllByRole("listitem")).toHaveLength(2);
  });

  it("focuses the alert when the acting row goes, then the next alert, then Filters as each is dismissed", async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(screen.getByRole("button", { name: "Remove Alpha" }));
    const alpha = within(alertList()).getByRole("listitem", { name: "Removed Alpha." });
    await waitFor(() => expect(alpha).toHaveFocus());
    await user.click(screen.getByRole("button", { name: "Remove Beta" }));
    const beta = within(alertList()).getByRole("listitem", { name: "Removed Beta." });
    await waitFor(() => expect(beta).toHaveFocus());

    await user.click(within(beta).getByRole("button", { name: "common:tableList.alerts.dismiss" }));
    await waitFor(() => expect(within(alertList()).getByRole("listitem", { name: "Removed Alpha." })).toHaveFocus());

    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.dismiss" }));
    expect(screen.queryByRole("list", { name: "common:tableList.alerts.label" })).not.toBeInTheDocument();
    await waitFor(() => expect(document.activeElement).toHaveAttribute("data-table-list-filters"));
  });

  it.each([
    {
      removal: "a refetch drops its row",
      setup: () => {
        const refetch = Promise.withResolvers<void>();
        render(<Harness refetched={refetch.promise} />);
        return { name: "Remove Beta after a refetch", message: "Removed Beta.", finish: refetch.resolve };
      },
    },
    {
      removal: "a child-only update hides it",
      setup: () => {
        const hide = Promise.withResolvers<void>();
        render(<HidingTable hide={hide.promise} />);
        return { name: "Hide Alpha", message: "Hid Alpha.", finish: hide.resolve };
      },
    },
  ])("moves focus to the alert only once the acting control goes, when $removal", async ({ setup }) => {
    const user = userEvent.setup();
    const { name, message, finish } = setup();
    const acting = screen.getByRole("button", { name });
    await user.click(acting);
    const alert = within(alertList()).getByRole("listitem", { name: message });
    expect(acting).toHaveFocus();

    await act(async () => finish());

    await waitFor(() => expect(acting).not.toBeInTheDocument());
    await waitFor(() => expect(alert).toHaveFocus());
  });

  it("undoes the action, removes the alert and focuses the row it brings back", async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(screen.getByRole("button", { name: "Remove Gamma" }));
    expect(screen.queryByRole("button", { name: "Remove Gamma" })).not.toBeInTheDocument();
    await user.click(within(alertList()).getByRole("button", { name: "common:tableList.alerts.undo" }));

    await waitFor(() => expect(screen.getByRole("button", { name: "Remove Gamma" })).toHaveFocus());
    expect(screen.queryByRole("list", { name: "common:tableList.alerts.label" })).not.toBeInTheDocument();
  });

  it("keeps a failed undo's alert with the reason and without another Undo", async () => {
    const user = userEvent.setup();
    render(<Harness failUndo />);

    await user.click(screen.getByRole("button", { name: "Remove Alpha" }));
    await user.click(within(alertList()).getByRole("button", { name: "common:tableList.alerts.undo" }));

    const failed = await within(alertList()).findByRole("listitem", { name: "Could not restore Alpha: slot taken" });
    await waitFor(() => expect(failed).toHaveFocus());
    expect(within(failed).queryByRole("button", { name: "common:tableList.alerts.undo" })).not.toBeInTheDocument();
    expect(within(failed).getByRole("button", { name: "common:tableList.alerts.dismiss" })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Remove Alpha" })).not.toBeInTheDocument();
  });

  it("focuses Filters after 5 seconds when an undone row never comes back", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    render(<Harness restores={false} />);

    await user.click(screen.getByRole("button", { name: "Remove Gamma" }));
    await user.click(within(alertList()).getByRole("button", { name: "common:tableList.alerts.undo" }));
    await act(() => vi.advanceTimersByTimeAsync(4000));
    expect(document.activeElement).not.toHaveAttribute("data-table-list-filters");

    await act(() => vi.advanceTimersByTimeAsync(1500));
    expect(document.activeElement).toHaveAttribute("data-table-list-filters");
  });

  it("keeps a pending focus request when the table's persistence identity changes", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { rerender } = render(
      <Harness restores={false} persistenceIdentity={{ parameterPrefix: "a", storageKey: "a" }} />,
    );

    await user.click(screen.getByRole("button", { name: "Remove Gamma" }));
    await user.click(within(alertList()).getByRole("button", { name: "common:tableList.alerts.undo" }));
    await act(() => vi.advanceTimersByTimeAsync(1000));
    expect(document.activeElement).not.toHaveAttribute("data-table-list-filters");
    rerender(<Harness restores={false} persistenceIdentity={{ parameterPrefix: "b", storageKey: "b" }} />);

    await act(() => vi.advanceTimersByTimeAsync(4500));
    expect(document.activeElement).toHaveAttribute("data-table-list-filters");
  });

  it("keeps focus on the surviving control when a handler dismisses one alert and pushes another", async () => {
    const user = userEvent.setup();
    render(<Harness />);
    await user.click(screen.getByRole("button", { name: "Report two changes for Alpha" }));

    const replace = screen.getByRole("button", { name: "Replace the first change for Alpha" });
    await user.click(replace);

    expect(within(alertList()).queryByRole("listitem", { name: "First change." })).not.toBeInTheDocument();
    expect(within(alertList()).getByRole("listitem", { name: "Replacement change." })).toBeVisible();
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(replace).toHaveFocus();
  });

  it("focuses an alert pushed while the parent commits, when nothing has focus", async () => {
    function CommitPush() {
      const alerts = useCreateTableListAlertsStore();
      return (
        <>
          <TableList
            alertsStore={alerts}
            config={config}
            rows={records}
            getRowId={(row) => row.id}
            features={{ filtering: false, sorting: false, pagination: false, columns: false }}
          />
          <span
            ref={() => {
              alerts.getState().push({ id: "loaded", message: "Loaded from a parent." });
            }}
          />
        </>
      );
    }
    render(<CommitPush />);

    await waitFor(() => expect(screen.getByRole("listitem", { name: "Loaded from a parent." })).toHaveFocus());
  });
});

describe("TableList alert stores", () => {
  it("shows each table's alerts only in that table", async () => {
    const user = userEvent.setup();
    function TwoTables() {
      const first = useCreateTableListAlertsStore();
      const second = useCreateTableListAlertsStore();
      return (
        <>
          <button type="button" onClick={() => second.getState().push({ id: "owner", message: "From the owner." })}>
            {"Report to second"}
          </button>
          <section aria-label="First">
            <PushingTable name="first" alertsStore={first} />
          </section>
          <section aria-label="Second">
            <PushingTable name="second" alertsStore={second} />
          </section>
        </>
      );
    }
    render(<TwoTables />);
    const first = screen.getByRole("region", { name: "First" });
    const second = screen.getByRole("region", { name: "Second" });

    await user.click(within(first).getByRole("button", { name: "Report Alpha to first" }));
    await user.click(screen.getByRole("button", { name: "Report to second" }));

    expect(
      within(first)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual([expect.stringContaining("first changed Alpha.")]);
    expect(
      within(second)
        .getAllByRole("listitem")
        .map((item) => item.textContent),
    ).toEqual([expect.stringContaining("From the owner.")]);
  });

  it("gives a nested table its own alerts, and focuses the outer Filters when the outer table's last alert goes", async () => {
    const user = userEvent.setup();
    const consoleError = vi.spyOn(console, "error");
    render(<PushingTable name="outer" rows={records.slice(0, 1)} filtering nested={<PushingTable name="inner" />} />);
    const [outer, inner] = document.querySelectorAll<HTMLElement>("[data-table-list]");

    await user.click(screen.getByRole("button", { name: "Report Beta to inner" }));
    await user.click(screen.getByRole("button", { name: "Report Alpha to outer" }));
    const outerAlert = screen.getByRole("listitem", { name: "outer changed Alpha." });
    const innerAlert = screen.getByRole("listitem", { name: "inner changed Beta." });
    expect(outerAlert.closest("[data-table-list]")).toBe(outer);
    expect(innerAlert.closest("[data-table-list]")).toBe(inner);

    await user.click(within(outerAlert).getByRole("button", { name: "common:tableList.alerts.dismiss" }));

    expect(innerAlert).toBeInTheDocument();
    await waitFor(() => expect(document.activeElement).toHaveAttribute("data-table-list-filters"));
    expect(document.activeElement?.closest("[data-table-list]")).toBe(outer);
    expect(consoleError).not.toHaveBeenCalled();
    consoleError.mockRestore();
  });

  it("returns focus to the outer row after an undo, past a table nested before the row's own controls", async () => {
    const user = userEvent.setup();
    render(
      <PushingTable
        name="outer"
        rows={records.slice(0, 1)}
        undoable
        nestedFirst
        nested={<PushingTable name="inner" rows={records.slice(0, 1)} />}
      />,
    );

    await user.click(screen.getByRole("button", { name: "Report Alpha to outer" }));
    const alert = screen.getByRole("listitem", { name: "outer changed Alpha." });
    await user.click(within(alert).getByRole("button", { name: "common:tableList.alerts.undo" }));

    await waitFor(() => expect(screen.getByRole("button", { name: "Report Alpha to outer" })).toHaveFocus());
  });

  it("keeps a table's own store while the page lends it another one", async () => {
    const user = userEvent.setup();
    const supplied = storeWith({ id: "supplied", message: "From the page." });
    const { rerender } = render(<PushingTable name="table" />);
    await user.click(screen.getByRole("button", { name: "Report Alpha to table" }));

    rerender(<PushingTable name="table" alertsStore={supplied} />);
    expect(within(alertList()).getByRole("listitem", { name: "From the page." })).toBeVisible();
    expect(screen.queryByRole("listitem", { name: "table changed Alpha." })).not.toBeInTheDocument();

    rerender(<PushingTable name="table" />);
    expect(within(alertList()).getByRole("listitem", { name: "table changed Alpha." })).toBeVisible();
    expect(screen.queryByRole("listitem", { name: "From the page." })).not.toBeInTheDocument();
  });

  it("reports a store given to two mounted tables and shows its alerts once", () => {
    restoreConsole = silenceConsole(["error"], [/already shows/]);
    const consoleError = console.error;
    const error = vi.mocked(consoleError);
    const store = createTableListAlertsStore();
    render(
      <>
        <PushingTable name="first" alertsStore={store} />
        <PushingTable name="second" alertsStore={store} />
      </>,
    );

    act(() => store.getState().push({ id: "shared", message: "Shared result." }));

    expect(error).toHaveBeenCalledExactlyOnceWith(expect.stringContaining("already shows"));
    expect(screen.getAllByRole("listitem", { name: "Shared result." })).toHaveLength(1);
  });

  it("announces and focuses an alert pushed before its table mounted", async () => {
    const seen: string[] = [];
    render(
      <>
        <PushingTable name="table" alertsStore={storeWith({ id: "early", message: "Pushed before mount." })} />
        <RegionProbe seen={seen} />
      </>,
    );

    // The region is empty at first commit, and the entry is added after, so it is announced.
    expect(seen).toEqual([""]);
    const alert = await screen.findByRole("listitem", { name: "Pushed before mount." });
    expect(alert.closest("[aria-live]")).not.toBeNull();
    await waitFor(() => expect(alert).toHaveFocus());
  });

  it("focuses a preloaded alert under StrictMode", async () => {
    render(
      <StrictMode>
        <PushingTable name="table" alertsStore={storeWith({ id: "early", message: "Pushed before mount." })} />
      </StrictMode>,
    );

    const alert = await screen.findByRole("listitem", { name: "Pushed before mount." });
    await waitFor(() => expect(alert).toHaveFocus());
    expect(screen.getAllByRole("listitem", { name: "Pushed before mount." })).toHaveLength(1);
  });

  it("drops shown alerts when another table takes the store, and announces alerts it has not shown", async () => {
    const user = userEvent.setup();
    const store = storeWith({ id: "shown", message: "Shown in the first view." });
    const seen: string[] = [];
    function Switcher() {
      const [view, setView] = useState<"first" | "second">("first");
      return (
        <>
          <button
            type="button"
            onClick={() => {
              store.getState().push({ id: "pending", message: "Pending for the second view." });
              setView("second");
            }}
          >
            {"Switch views"}
          </button>
          {view === "first" ? (
            <PushingTable key="first" name="first" alertsStore={store} />
          ) : (
            <>
              <PushingTable key="second" name="second" alertsStore={store} />
              <RegionProbe seen={seen} />
            </>
          )}
        </>
      );
    }
    render(<Switcher />);
    await screen.findByRole("listitem", { name: "Shown in the first view." });

    await user.click(screen.getByRole("button", { name: "Switch views" }));

    const pending = await screen.findByRole("listitem", { name: "Pending for the second view." });
    expect(seen).toEqual([""]);
    expect(pending.closest("[aria-live]")).not.toBeNull();
    expect(screen.queryByRole("listitem", { name: "Shown in the first view." })).not.toBeInTheDocument();
  });

  it("counts an alert shown in the commit that re-attaches its table, so another table drops it", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    // A new page registry gives the table a new root callback, so it detaches and attaches again in one commit.
    const registries = [createTableListPageRegistry(), createTableListPageRegistry()];
    function Reattach() {
      const [step, setStep] = useState<"first" | "reattached" | "second">("first");
      return (
        <>
          <button
            type="button"
            onClick={() => {
              store.getState().push({ id: "reattached", message: "Shown while re-attaching." });
              setStep("reattached");
            }}
          >
            {"Re-attach and report"}
          </button>
          <button type="button" onClick={() => setStep("second")}>
            {"Switch views"}
          </button>
          {step === "second" ? (
            <PushingTable key="second" name="second" alertsStore={store} />
          ) : (
            <TableListPageRegistryContext value={registries[step === "first" ? 0 : 1]}>
              <PushingTable key="first" name="first" alertsStore={store} />
            </TableListPageRegistryContext>
          )}
        </>
      );
    }
    render(<Reattach />);

    await user.click(screen.getByRole("button", { name: "Re-attach and report" }));
    await screen.findByRole("listitem", { name: "Shown while re-attaching." });

    await user.click(screen.getByRole("button", { name: "Switch views" }));

    expect(screen.queryByRole("listitem", { name: "Shown while re-attaching." })).not.toBeInTheDocument();
    expect(store.getState().entries).toEqual([]);
  });
});

/** A one-row table whose acting control a child-only update hides once `hide` settles. */
function HidingTable({ hide }: { hide: Promise<void> }) {
  function HidingReport({ row }: { row: TestRecord }) {
    const alerts = useTableListAlerts();
    const [hidden, setHidden] = useState(false);
    if (hidden) return null;
    return (
      <button
        type="button"
        onClick={() => {
          alerts.push({ id: `hidden-${row.id}`, message: `Hid ${row.title}.` });
          void hide.then(() => setHidden(true));
        }}
      >
        {`Hide ${row.title}`}
      </button>
    );
  }
  return (
    <TableList
      config={config}
      rows={records.slice(0, 1)}
      getRowId={(row) => row.id}
      presentations={{ table: "all", cards: false }}
      features={{ filtering: false, sorting: false, pagination: false, columns: false }}
      rowActions={{
        id: "actions",
        label: "Actions",
        renderCell: ({ row }) => <HidingReport row={row} />,
        renderInteraction: () => null,
      }}
    />
  );
}

/** A table whose row actions report straight into `store`, with an Undo that returns focus to the row. */
function StoreTable({
  store,
  generation = 0,
  ...props
}: {
  store: TableListAlertsStore;
  /** Re-keys each row's control, replacing it while the row-actions wrapper stays mounted. */
  generation?: number;
} & Partial<TableListProps<TestRecord>>) {
  return (
    <TableList
      alertsStore={store}
      config={config}
      rows={records}
      getRowId={(row) => row.id}
      presentations={{ table: "all", cards: false }}
      features={{
        filtering: { value: emptyFilters, onChange: () => undefined },
        sorting: false,
        pagination: false,
        columns: false,
      }}
      rowActions={{
        id: "actions",
        label: "Actions",
        renderCell: ({ row }) => (
          <button
            key={generation}
            type="button"
            onClick={() =>
              store.getState().push({
                id: `changed-${row.id}`,
                message: `Changed ${row.title}.`,
                undo: { run: async () => undefined, focusRowId: row.id },
              })
            }
          >
            {`Change ${row.title}`}
          </button>
        ),
        renderInteraction: () => null,
      }}
      {...props}
    />
  );
}

describe("TableList alert focus", () => {
  it("counts the focus window of a batch pushed before mount from when its table shows it", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const store = storeWith({ id: "older", message: "Older." }, { id: "newer", message: "Newer." });
    await act(() => vi.advanceTimersByTimeAsync(3000));
    function Page({ acting, table, generation = 0 }: { acting: boolean; table: boolean; generation?: number }) {
      return (
        <>
          {acting && <button type="button">{"Acting"}</button>}
          {table && <StoreTable store={store} generation={generation} />}
        </>
      );
    }
    const { rerender } = render(<Page acting table={false} />);
    act(() => screen.getByRole("button", { name: "Acting" }).focus());

    rerender(<Page acting table />);
    const newer = await screen.findByRole("listitem", { name: "Newer." });
    expect(screen.getByRole("button", { name: "Acting" })).toHaveFocus();
    await act(() => vi.advanceTimersByTimeAsync(1000));

    // Removing the acting control and changing a row control in one commit lets the table see focus go.
    rerender(<Page acting={false} table generation={1} />);

    await waitFor(() => expect(newer).toHaveFocus());
  });

  it("moves focus to the neighbouring alert when the owner dismisses one while focus is inside it", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    render(<StoreTable store={store} />);
    act(() =>
      store.getState().push(
        {
          id: "first",
          message: "First change.",
          actions: (
            <button type="button" onClick={() => store.getState().dismiss("first")}>
              {"Done"}
            </button>
          ),
        },
        { id: "second", message: "Second change." },
      ),
    );

    await user.click(screen.getByRole("button", { name: "Done" }));

    expect(screen.queryByRole("listitem", { name: "First change." })).not.toBeInTheDocument();
    expect(screen.getByRole("listitem", { name: "Second change." })).toHaveFocus();
  });

  it("drops a batch pushed after mount, shown by the alert stack alone, when another table takes the store", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    function Switcher() {
      const [view, setView] = useState<"first" | "second">("first");
      return (
        <>
          <button type="button" onClick={() => setView("second")}>
            {"Switch views"}
          </button>
          <PushingTable key={view} name={view} alertsStore={store} />
        </>
      );
    }
    render(<Switcher />);
    act(() => store.getState().push({ id: "a", message: "Batch A." }, { id: "b", message: "Batch B." }));
    await screen.findByRole("listitem", { name: "Batch B." });

    await user.click(screen.getByRole("button", { name: "Switch views" }));

    expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
    expect(store.getState().entries).toEqual([]);
  });

  it("does not show in the next table an alert the previous one showed in the commit just before", () => {
    const store = createTableListAlertsStore();
    let switchViews: () => void = () => undefined;
    function Switcher() {
      const [view, setView] = useState<"first" | "second">("first");
      switchViews = () => setView("second");
      return <PushingTable key={view} name={view} alertsStore={store} />;
    }
    render(<Switcher />);

    act(() => {
      flushSync(() => store.getState().push({ id: "shown", message: "Shown by the first table." }));
      expect(screen.getByRole("listitem", { name: "Shown by the first table." })).toBeInTheDocument();
      flushSync(() => switchViews());
    });

    expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
    expect(store.getState().entries).toEqual([]);
  });

  it("follows a restored row's control when it is replaced inside its row actions", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const { rerender } = render(<StoreTable store={store} />);
    await user.click(screen.getByRole("button", { name: "Change Beta" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));
    const before = screen.getByRole("button", { name: "Change Beta" });
    await waitFor(() => expect(before).toHaveFocus());

    rerender(<StoreTable store={store} generation={1} />);

    const after = screen.getByRole("button", { name: "Change Beta" });
    expect(after).not.toBe(before);
    await waitFor(() => expect(after).toHaveFocus());
  });

  it("keeps focus on a restored row whose control is replaced after another alert is pushed", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const { rerender } = render(<StoreTable store={store} />);
    await user.click(screen.getByRole("button", { name: "Change Beta" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Change Beta" })).toHaveFocus());
    act(() => store.getState().push({ id: "later", message: "Later change." }));
    await screen.findByRole("listitem", { name: "Later change." });

    rerender(<StoreTable store={store} generation={1} />);

    const after = screen.getByRole("button", { name: "Change Beta" });
    await waitFor(() => expect(after).toHaveFocus());
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(after).toHaveFocus();
  });

  it.each([
    { when: "its undo also pushes an alert", pushedByUndo: true },
    { when: "another alert is pushed while it is on its way", pushedByUndo: false },
  ])("focuses the restored row when $when", async ({ pushedByUndo }) => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const withoutBeta = records.filter((row) => row.id !== "2");
    const { rerender } = render(<StoreTable store={store} rows={withoutBeta} />);
    act(() =>
      store.getState().push({
        id: "removed-2",
        message: "Removed Beta.",
        undo: {
          run: async () => {
            if (pushedByUndo) store.getState().push({ id: "restored-2", message: "Restored Beta." });
          },
          focusRowId: "2",
        },
      }),
    );
    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));
    if (pushedByUndo) await screen.findByRole("listitem", { name: "Restored Beta." });
    else {
      await waitFor(() => expect(screen.queryByRole("listitem", { name: "Removed Beta." })).not.toBeInTheDocument());
      act(() => store.getState().push({ id: "other", message: "Other change." }));
      await screen.findByRole("listitem", { name: "Other change." });
    }

    rerender(<StoreTable store={store} rows={records} />);

    await waitFor(() => expect(screen.getByRole("button", { name: "Change Beta" })).toHaveFocus());
  });

  it("disables Undo and Dismiss while an undo runs, and ignores a second undo", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const pending = Promise.withResolvers<void>();
    const run = vi.fn(() => pending.promise);
    render(<StoreTable store={store} />);
    act(() => store.getState().push({ id: "changed", message: "Changed Beta.", undo: { run, focusRowId: "2" } }));

    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));

    const undoing = screen.getByRole("button", { name: "common:tableList.alerts.undoing" });
    expect(undoing).toBeDisabled();
    expect(undoing).toHaveAttribute("aria-busy", "true");
    expect(screen.getByRole("button", { name: "common:tableList.alerts.dismiss" })).toBeDisabled();
    await act(() => store.getState().undo("changed"));
    expect(run).toHaveBeenCalledOnce();
    await act(async () => pending.resolve());
  });

  it("shows the default failure, focused and without Undo, when an undo fails without a description", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    render(<StoreTable store={store} />);
    act(() =>
      store.getState().push({
        id: "changed",
        message: "Changed Beta.",
        undo: { run: () => Promise.reject(new Error("slot taken")), focusRowId: "2" },
      }),
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));

    const failed = await screen.findByRole("listitem", { name: "common:tableList.alerts.undoFailed" });
    await waitFor(() => expect(failed).toHaveFocus());
    expect(within(failed).queryByRole("button", { name: "common:tableList.alerts.undo" })).not.toBeInTheDocument();
  });

  it("focuses Filters after an undo that names no row", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    render(<StoreTable store={store} />);
    act(() => store.getState().push({ id: "changed", message: "Changed.", undo: { run: async () => undefined } }));

    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));

    await waitFor(() => expect(document.activeElement).toHaveAttribute("data-table-list-filters"));
  });

  it.each([
    {
      table: "a sorting-only table",
      features: {
        filtering: false,
        sorting: { value: [], onChange: () => undefined },
        pagination: false,
        columns: false,
      },
      focused: (element: Element | null) => expect(element).toHaveAttribute("data-table-list-panel-trigger", "sorting"),
    },
    {
      table: "a table with every feature off",
      features: { filtering: false, sorting: false, pagination: false, columns: false },
      focused: (element: Element | null) => expect(element).toBe(document.body),
    },
  ] as const)(
    "hands focus to the first toolbar control left in $table when its last alert goes",
    async ({ features, focused }) => {
      const user = userEvent.setup();
      const store = storeWith({ id: "only", message: "Only alert." });
      render(<StoreTable store={store} features={features} />);
      const alert = await screen.findByRole("listitem", { name: "Only alert." });

      await user.click(within(alert).getByRole("button", { name: "common:tableList.alerts.dismiss" }));

      expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
      focused(document.activeElement);
    },
  );

  it("focuses a restored row whose id holds quotes and backslashes", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const quoted = { ...records[1], id: 'a"b\\c' };
    const { rerender } = render(<StoreTable store={store} rows={[records[0]]} />);
    act(() =>
      store.getState().push({
        id: "removed",
        message: "Removed Beta.",
        undo: { run: async () => undefined, focusRowId: quoted.id },
      }),
    );
    await user.click(screen.getByRole("button", { name: "common:tableList.alerts.undo" }));

    rerender(<StoreTable store={store} rows={[records[0], quoted]} />);

    await waitFor(() => expect(screen.getByRole("button", { name: "Change Beta" })).toHaveFocus());
  });

  it("keeps a pending restored-row focus through a language switch, without reporting a clash", async () => {
    const user = userEvent.setup();
    const consoleError = vi.spyOn(console, "error");
    const i18n = createInstance();
    await i18n.use(ICU).init({
      lng: "en-US",
      fallbackLng: "en-US",
      defaultNS: "common",
      resources: {
        "en-US": { common: commonEnglish, tableListExamples: examplesEnglish },
        "fr-FR": { common: commonEnglish, tableListExamples: { ...examplesEnglish, records: "Dossiers" } },
      },
      interpolation: { escapeValue: false },
      react: { useSuspense: false },
    });
    const store = createTableListAlertsStore();
    const table = (rows: readonly TestRecord[]) => (
      <I18nextProvider i18n={i18n}>
        <StoreTable store={store} rows={rows} />
      </I18nextProvider>
    );
    const { rerender } = render(table(records.filter((row) => row.id !== "2")));
    act(() =>
      store
        .getState()
        .push({ id: "removed", message: "Removed Beta.", undo: { run: async () => undefined, focusRowId: "2" } }),
    );
    await user.click(screen.getByRole("button", { name: commonEnglish.tableList.alerts.undo }));
    await waitFor(() => expect(screen.queryByRole("listitem")).not.toBeInTheDocument());

    await act(() => i18n.changeLanguage("fr-FR"));
    rerender(table(records));

    await waitFor(() => expect(screen.getByRole("button", { name: "Change Beta" })).toHaveFocus());
    expect(consoleError).not.toHaveBeenCalledWith(expect.stringContaining("already shows"));
    consoleError.mockRestore();
  });

  it("passes accessibility checks with an undoable and a failed alert shown", async () => {
    const user = userEvent.setup();
    const store = createTableListAlertsStore();
    const { container } = await renderWithRealI18n(<StoreTable store={store} />, {
      resources: { common: commonEnglish, tableListExamples: examplesEnglish },
      defaultNS: "common",
    });
    act(() =>
      store.getState().push(
        {
          id: "failing",
          message: "Changed Alpha.",
          undo: { run: () => Promise.reject(new Error("no")), focusRowId: "1" },
        },
        { id: "undoable", message: "Changed Beta.", undo: { run: async () => undefined, focusRowId: "2" } },
      ),
    );
    const failing = screen.getByRole("listitem", { name: "Changed Alpha." });
    await user.click(within(failing).getByRole("button", { name: commonEnglish.tableList.alerts.undo }));
    await screen.findByRole("listitem", { name: commonEnglish.tableList.alerts.undoFailed });

    expect(screen.getByRole("button", { name: commonEnglish.tableList.alerts.undo })).toBeVisible();
    await expectAccessible(container);
  });
});
