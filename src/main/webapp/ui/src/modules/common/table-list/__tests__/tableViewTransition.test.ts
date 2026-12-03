import { describe, expect, it } from "vitest";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { initialQueryState } from "../hooks/useTableList";
import { transition, type ViewState } from "../hooks/useTableViewState";
import type { CollectionQueryState } from "../types";

type TestRecord = { id: string; title: string };
type State = CollectionQueryState<TestRecord>;

const base = initialQueryState(
  resolveCollectionConfig<TestRecord>({
    slug: "records",
    idField: "id",
    useAsTitle: "title",
    labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
    defaultColumns: ["title"],
    fields: [
      { name: "id", type: "text", labelKey: "tableListExamples:fields.id", list: false },
      { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
    ],
  }),
);
const searching = (search: string): State => ({ ...base, filters: { ...base.filters, search } });
const adoptB = (state: State): State => ({
  ...state,
  filters: { ...state.filters, search: `${state.filters.search}>b` },
});

const blocked: ViewState<TestRecord> = { kind: "blocked", seen: "A", state: searching("a") };
const ready: ViewState<TestRecord> = { kind: "ready", seen: "A", state: searching("a") };
const rejected: ViewState<TestRecord> = { kind: "rejected", seen: "A", state: searching("a"), pending: searching("x") };

describe("transition", () => {
  it("navigates to an adoptable view from the accepted state, dropping a pending edit", () => {
    expect(transition(rejected, { type: "navigate", seen: "B", adopt: adoptB })).toEqual({
      kind: "ready",
      seen: "B",
      state: searching("a>b"),
    });
  });

  it("navigates to a blocked view, keeping the accepted state to adopt from and dropping a pending edit", () => {
    expect(transition(rejected, { type: "navigate", seen: "B", adopt: null })).toEqual({
      kind: "blocked",
      seen: "B",
      state: searching("a"),
    });
  });

  it("resolves a blocked view, and leaves an adopted one as it is", () => {
    expect(transition(blocked, { type: "resolve", adopt: adoptB })).toEqual({
      kind: "ready",
      seen: "A",
      state: searching("a>b"),
    });
    expect(transition(ready, { type: "resolve", adopt: adoptB })).toBe(ready);
  });

  it("accepts an edit over any view", () => {
    expect(transition(blocked, { type: "accept", seen: "C", state: searching("c") })).toEqual({
      kind: "ready",
      seen: "C",
      state: searching("c"),
    });
  });

  it("holds a rejected edit beside the accepted state, and drops it while blocked", () => {
    expect(transition(ready, { type: "reject", pending: searching("y") })).toEqual({
      kind: "rejected",
      seen: "A",
      state: searching("a"),
      pending: searching("y"),
    });
    expect(transition(blocked, { type: "reject", pending: searching("y") })).toBe(blocked);
  });
});
