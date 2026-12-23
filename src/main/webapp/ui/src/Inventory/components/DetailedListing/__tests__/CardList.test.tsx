import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import React from "react";
import { afterEach, describe, expect, test, vi } from "vitest";
import type { InventoryRecord } from "../../../../stores/definitions/InventoryRecord";
import CardList from "../CardList";

/*
 * The real card needs the root store and search context. These tests are about
 * the list's keys, so a stand-in card with its own local state is enough: if a
 * key moves to another record, so does the stand-in's state.
 */
vi.mock("../Card", () => ({
  default: ({ record }: { record: InventoryRecord }) => {
    const [open, setOpen] = React.useState(false);
    return (
      <button type="button" aria-pressed={open} onClick={() => setOpen(true)}>
        {record.name}
      </button>
    );
  },
}));

const mkRecord = (globalId: string | null, name: string): InventoryRecord =>
  ({ globalId, name }) as unknown as InventoryRecord;

afterEach(() => {
  vi.restoreAllMocks();
});

describe("CardList", () => {
  test("renders a record that a later page repeats once per occurrence, without duplicate keys", () => {
    const consoleError = vi.spyOn(console, "error");
    const first = mkRecord("SA1", "First");
    const second = mkRecord("SA2", "Second");

    render(<CardList records={[first, second, first]} />);

    const items = within(screen.getByRole("list")).getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toEqual(["First", "Second", "First"]);
    expect(consoleError).not.toHaveBeenCalled();
  });

  test("records without a global ID still render", () => {
    const consoleError = vi.spyOn(console, "error");

    render(<CardList records={[mkRecord(null, "New A"), mkRecord(null, "New B")]} />);

    expect(within(screen.getByRole("list")).getAllByRole("listitem")).toHaveLength(2);
    expect(consoleError).not.toHaveBeenCalled();
  });

  test("re-sorting keeps a card's local state with its record", async () => {
    const user = userEvent.setup();
    const first = mkRecord("SA1", "First");
    const second = mkRecord("SA2", "Second");
    const { rerender } = render(<CardList records={[first, second]} />);

    await user.click(screen.getByRole("button", { name: "First" }));
    rerender(<CardList records={[second, first]} />);

    expect(screen.getByRole("button", { name: "First" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "Second" })).toHaveAttribute("aria-pressed", "false");
  });
});
