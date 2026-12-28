import { render } from "@testing-library/react";
import { expect } from "vitest";
import { TableListReorderingPage } from "../pageObjects/TableListReorderingPage";
import { reorderingStorageKey, reorderingWhere, TableListReorderingStory } from "../TableListReordering.story";

export const initialFilters = Array.from({ length: 12 }, (_, index) => `rule-${index + 1}`).join(",");

export function storedView(): { columns: string | null; sort: string | null; where: string | null } | null {
  const value = localStorage.getItem(reorderingStorageKey);
  return value ? JSON.parse(value) : null;
}

export async function renderStory(persist = false): Promise<TableListReorderingPage> {
  if (persist) localStorage.removeItem(reorderingStorageKey);
  const search = `?${new URLSearchParams({ "reordering-browser.where": reorderingWhere })}`;
  render(<TableListReorderingStory persist={persist} search={search} />);
  const table = new TableListReorderingPage();
  await expect.element(table.filterState).toHaveTextContent(initialFilters);
  if (persist) await expect.poll(() => storedView()?.where).toBe(reorderingWhere);
  await table.resetCommitCounts();
  await expect.element(table.commitCounts).toHaveTextContent("0,0,0");
  return table;
}
