import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { StrictMode, useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import {
  createTableListAlertsStore,
  useCreateTableListAlertsStore,
} from "@/modules/common/stores/tableListAlertsStore";
import { createTableListPageRegistry, TableListPageRegistryContext } from "../TableListPageRegistry";
import { records } from "./fixtures/tableList";
import { alertList, PushingTable, storeWith } from "./fixtures/tableListAlerts";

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

let restoreConsole: (() => void) | undefined;
afterEach(() => {
  vi.useRealTimers();
  restoreConsole?.();
  restoreConsole = undefined;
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
