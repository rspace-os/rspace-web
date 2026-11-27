import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { useState } from "react";
import { describe, expect, it, onTestFinished, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import { databaseIdFromGlobalId, type RelationshipSource } from "@/modules/common/relationship-picker/sources";
import { FilterValueInput } from "@/modules/common/table-list/components/FilterValueInput";
import { instrumentRelationshipSources as relationshipSources } from "@/modules/inventory/instrumentRelationshipSource";
import { fixtureSource, listInstruments } from "./fixtures/relationshipPicker";

function renderPicker(onChange: (value: string) => void, searchDebounceMs?: number) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <RelationshipPicker
        sources={[{ ...relationshipSources.instruments, searchDebounceMs }]}
        value=""
        onChange={onChange}
        ariaLabel="Relationship"
      />
    </QueryClientProvider>,
  );
}

function MultiSourcePicker({ sources }: { sources: readonly RelationshipSource[] }) {
  const [value, setValue] = useState("");
  return <RelationshipPicker sources={sources} value={value} onChange={setValue} ariaLabel="Relationships" multiple />;
}

describe("relationship picker search", () => {
  it("isolates searches and selected-value restores across caller scopes", async () => {
    const user = userEvent.setup();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const search = vi.fn(async () => []);
    const resolveMany = vi.fn(async () => ({ FX42: { globalId: "FX42", name: "Target 42" } }));
    const source = { ...fixtureSource, search, resolveMany };
    const picker = (authScope: string, value: string) => (
      <QueryClientProvider client={queryClient}>
        <RelationshipPicker
          sources={[source]}
          authScope={authScope}
          value={value}
          onChange={vi.fn()}
          ariaLabel="Scoped relationship"
          multiple
        />
      </QueryClientProvider>
    );
    const view = render(picker("caller-one", ""));
    await user.type(screen.getByRole("combobox", { name: "Scoped relationship" }), "t");
    await waitFor(() => expect(search).toHaveBeenCalledTimes(1));
    view.rerender(picker("caller-two", ""));
    await waitFor(() => expect(search).toHaveBeenCalledTimes(2));

    view.rerender(picker("caller-one", "FX42"));
    expect(await within(screen.getByRole("toolbar")).findByText("Target 42")).toBeVisible();
    expect(resolveMany).toHaveBeenCalledTimes(1);
    view.rerender(picker("caller-two", "FX42"));
    await waitFor(() => expect(resolveMany).toHaveBeenCalledTimes(2));
    expect(await within(screen.getByRole("toolbar")).findByText("Target 42")).toBeVisible();
  });

  it("searches and merges multiple source collections without collapsing equal document IDs across collections", async () => {
    const user = userEvent.setup();
    const calls: string[] = [];
    const source = (id: string, label: string) => ({
      id,
      search: async (term: string) => {
        calls.push(`${id}:${term}`);
        return [{ id: 1, name: label }];
      },
      ownsValue: (value: string) => value === `${id}:1`,
      toOption: (document: unknown) => {
        const item = document as { name: string };
        return { value: `${id}:1`, label: item.name };
      },
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MultiSourcePicker sources={[source("users", "Alice"), source("groups", "Editors")]} />
      </QueryClientProvider>,
    );

    await user.type(screen.getByRole("combobox", { name: "Relationships" }), "al");
    expect(await screen.findByRole("option", { name: "Alice" })).toBeInTheDocument();
    expect(await screen.findByRole("option", { name: "Editors" })).toBeInTheDocument();
    expect(calls).toEqual(expect.arrayContaining(["users:al", "groups:al"]));

    await user.click(screen.getByRole("option", { name: "Alice" }));
    await user.type(screen.getByRole("combobox", { name: "Relationships" }), "al");
    await screen.findByRole("option", { name: "Editors" });
    await user.click(screen.getByRole("option", { name: "Editors" }));
    expect(screen.getByText("Alice")).toBeInTheDocument();
    expect(screen.getByText("Editors")).toBeInTheDocument();
  });

  it("prompts for a search term before requesting options", async () => {
    const user = userEvent.setup();
    const requests: URL[] = [];
    listInstruments((url) => requests.push(url));
    renderPicker(vi.fn());

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.openOptions" }));

    expect(await screen.findByText("common:relationshipPicker.enterSearchTerm")).toBeVisible();
    expect(requests).toHaveLength(0);
  });

  it("neither searches nor lists options for a term under the source's minimum length, and still browses an empty term", async () => {
    const user = userEvent.setup();
    const terms: string[] = [];
    const source: RelationshipSource = {
      ...fixtureSource,
      browsable: true,
      minimumSearchLength: 3,
      search: async (term) => {
        terms.push(term);
        return [{ globalId: "FX1", name: "Fixture one" }];
      },
    };
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <RelationshipPicker sources={[source]} value="" onChange={vi.fn()} ariaLabel="Relationship" />
      </QueryClientProvider>,
    );

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.openOptions" }));
    expect(await screen.findByRole("option", { name: "Fixture one" })).toBeVisible();

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "F");
    expect(await screen.findByText("common:relationshipPicker.searchTooShort")).toBeVisible();
    expect(screen.queryByRole("option")).not.toBeInTheDocument();

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "ix");
    expect(await screen.findByRole("option", { name: "Fixture one" })).toBeVisible();
    expect(terms).toEqual(["", "Fix"]);
  });

  it("sends a short term only to the sources whose minimum length it meets", async () => {
    const user = userEvent.setup();
    const calls: string[] = [];
    const source = (id: string, label: string, minimumSearchLength: number): RelationshipSource => ({
      id,
      minimumSearchLength,
      search: async (term) => {
        calls.push(`${id}:${term}`);
        return [{ name: label }];
      },
      ownsValue: (value) => value === `${id}:1`,
      toOption: (document) => ({ value: `${id}:1`, label: (document as { name: string }).name }),
    });
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MultiSourcePicker sources={[source("users", "Alice", 1), source("groups", "Editors", 3)]} />
      </QueryClientProvider>,
    );

    await user.type(screen.getByRole("combobox", { name: "Relationships" }), "al");

    expect(await screen.findByRole("option", { name: "Alice" })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Editors" })).not.toBeInTheDocument();
    expect(calls).toContain("users:al");
    expect(calls.filter((call) => call.startsWith("groups:"))).toEqual([]);
  });

  it("says how long a term the sources not searched yet need when the searched ones find nothing", async () => {
    const user = userEvent.setup();
    const source = (id: string, label: string, minimumSearchLength: number): RelationshipSource => ({
      id,
      minimumSearchLength,
      search: async (term) => (label.toLowerCase().includes(term.toLowerCase()) ? [{ name: label }] : []),
      ownsValue: (value) => value === `${id}:1`,
      toOption: (document) => ({ value: `${id}:1`, label: (document as { name: string }).name }),
    });
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MultiSourcePicker sources={[source("users", "Alice", 1), source("groups", "Editors", 3)]} />
      </QueryClientProvider>,
    );

    await user.type(screen.getByRole("combobox", { name: "Relationships" }), "ed");
    expect(await screen.findByText("common:relationshipPicker.emptySearchMore")).toBeVisible();

    await user.type(screen.getByRole("combobox", { name: "Relationships" }), "i");
    expect(await screen.findByRole("option", { name: "Editors" })).toBeVisible();
  });

  it("reports when a filtered search is still loading", async () => {
    const user = userEvent.setup();
    const response = Promise.withResolvers<void>();
    onTestFinished(() => response.resolve());
    server.use(
      http.get("/api/v2/instruments", async () => {
        await response.promise;
        return HttpResponse.json({ docs: [] });
      }),
    );
    renderPicker(vi.fn());

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "Conf");

    expect(await screen.findByText("common:loading")).toHaveAttribute("role", "status");
  });

  it("searches by global ID through the row ID", async () => {
    const user = userEvent.setup();
    const requests: URL[] = [];
    listInstruments((url) => requests.push(url));
    renderPicker(vi.fn());

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "IN123");

    expect(await screen.findByRole("option", { name: "Confocal microscope IN123" })).toBeInTheDocument();
    expect(requests.at(-1)?.searchParams.get("where")).toBe("id==123");
    // Seeded and baseline rows have negative IDs, such as US-3; zero and malformed IDs are rejected.
    expect(databaseIdFromGlobalId("us-3", "US")).toBe(-3);
    expect(["US0", "US--3", "IN3"].map((value) => databaseIdFromGlobalId(value, "US"))).toEqual([null, null, null]);
  });

  it("searches once for a term typed and corrected within the debounce wait", async () => {
    const user = userEvent.setup();
    const requests: URL[] = [];
    listInstruments((url) => requests.push(url));
    renderPicker(vi.fn(), 200);

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "IN124{Backspace}3");

    expect(await screen.findByRole("option", { name: "Confocal microscope IN123" })).toBeInTheDocument();
    const searches = requests.map((url) => url.searchParams.get("where"));
    expect(searches.filter((where) => where?.startsWith("id=="))).toEqual(["id==123"]);
  });

  it("waits for the debounced term before searching a term at the minimum length", async () => {
    const user = userEvent.setup();
    const terms: string[] = [];
    const source: RelationshipSource = {
      ...fixtureSource,
      minimumSearchLength: 3,
      searchDebounceMs: 200,
      search: async (term) => {
        terms.push(term);
        return [{ globalId: "FX1", name: "Fixture one" }];
      },
    };
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <RelationshipPicker sources={[source]} value="" onChange={vi.fn()} ariaLabel="Relationship" />
      </QueryClientProvider>,
    );

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "Fix");

    expect(await screen.findByRole("option", { name: "Fixture one" })).toBeVisible();
    expect(terms).toEqual(["Fix"]);
  });

  it("searches each term at once without a debounce wait", async () => {
    const user = userEvent.setup();
    const requests: URL[] = [];
    listInstruments((url) => requests.push(url));
    renderPicker(vi.fn(), 0);

    await user.type(screen.getByRole("combobox", { name: "Relationship" }), "IN124{Backspace}3");

    await waitFor(() => expect(requests.map((url) => url.searchParams.get("where"))).toContain("id==124"));
    expect(await screen.findByRole("option", { name: "Confocal microscope IN123" })).toBeInTheDocument();
  });

  it("keeps support for disabling options when an availability source is supplied", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    listInstruments();
    render(
      <QueryClientProvider client={queryClient}>
        <RelationshipPicker
          sources={[relationshipSources.instruments]}
          availabilitySource={{
            queryKey: ["test-relationship-option-availability"],
            loadUnavailable: async () => ({ IN123: { reason: "test-unavailable" } }),
            renderUnavailable: () => "common:relationshipPicker.availabilityFailed",
          }}
          value=""
          onChange={onChange}
          ariaLabel="Relationship"
        />
      </QueryClientProvider>,
    );

    const picker = screen.getByRole("combobox", { name: "Relationship" });
    await user.type(picker, "Conf");

    const option = await screen.findByRole("option", {
      name: "Confocal microscope IN123 common:relationshipPicker.availabilityFailed",
    });
    expect(await within(option).findByText("common:relationshipPicker.availabilityFailed")).toBeVisible();
    expect(option).toHaveAttribute("aria-disabled", "true");

    await user.keyboard("{ArrowDown}{Enter}");

    expect(onChange).not.toHaveBeenCalled();
  });
});

describe("relationship picker availability", () => {
  it.each([
    { state: "still checking", loadUnavailable: () => new Promise<never>(() => undefined), multiple: false },
    { state: "failed", loadUnavailable: () => Promise.reject(new Error("down")), multiple: false },
    { state: "still checking", loadUnavailable: () => new Promise<never>(() => undefined), multiple: true },
    { state: "failed", loadUnavailable: () => Promise.reject(new Error("down")), multiple: true },
  ])(
    "disables every option while availability is $state (multiple: $multiple)",
    async ({ loadUnavailable, multiple }) => {
      const user = userEvent.setup();
      const onChange = vi.fn();
      listInstruments();
      render(
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
          <RelationshipPicker
            sources={[relationshipSources.instruments]}
            availabilitySource={{
              queryKey: ["test-relationship-option-availability", multiple],
              loadUnavailable,
              renderUnavailable: () => "unavailable",
            }}
            value=""
            onChange={onChange}
            ariaLabel="Relationship"
            multiple={multiple}
          />
        </QueryClientProvider>,
      );

      await user.type(screen.getByRole("combobox", { name: "Relationship" }), "Conf");
      const option = await screen.findByRole("option", { name: /^Confocal microscope/ });
      await waitFor(() => expect(option).toHaveAttribute("aria-disabled", "true"));
      await user.click(option);

      expect(onChange).not.toHaveBeenCalled();
    },
  );
});

describe("relationship filter value picker", () => {
  function browsingSource(searches: string[]): RelationshipSource {
    return {
      id: "fixture-locations",
      globalIdPrefix: "FX",
      browsable: true,
      search: async (term) => {
        searches.push(term);
        return [{ id: 12, name: "Cold room" }];
      },
      ownsValue: (value) => /^FX\d+$/.test(value),
      toOption: (document) => {
        const location = document as { id: number; name: string };
        return { value: `FX${location.id}`, label: location.name };
      },
    };
  }

  function renderFilterValue(source: RelationshipSource) {
    const field = resolveCollectionConfig<{ id: string; location: string }>({
      slug: "fixtures",
      idField: "id",
      useAsTitle: "id",
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      defaultColumns: ["id"],
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id" },
        {
          name: "location",
          type: "relationship",
          relationTo: "fixture-locations",
          hasMany: false,
          labelKey: "tableList.fields.location",
          filterPicker: { resource: "fixture-locations", identity: "globalId", globalIdPrefix: "FX" },
          capabilities: { filterOperators: ["equals"] },
        },
      ],
    }).fields[1];
    const onChange = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <FilterValueInput
          field={field}
          sources={{ "fixture-locations": source }}
          operator="equals"
          value=""
          number={1}
          onChange={onChange}
        />
      </QueryClientProvider>,
    );
    return onChange;
  }

  it("lists a browsable source's choices before the user types", async () => {
    const user = userEvent.setup();
    const searches: string[] = [];
    const onChange = renderFilterValue(browsingSource(searches));

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.openOptions" }));
    await user.click(await screen.findByRole("option", { name: "Cold room" }));

    expect(searches).toContain("");
    expect(onChange).toHaveBeenCalledWith("FX12");
  });
});
