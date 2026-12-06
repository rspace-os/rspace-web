import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, renderHook, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import {
  relationshipPickerQueryKeys,
  useSelectedRelationshipOptions,
} from "@/modules/common/relationship-picker/queries";
import { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import { instrumentRelationshipSources as relationshipSources } from "@/modules/inventory/instrumentRelationshipSource";
import { fixtureSource } from "./fixtures/relationshipPicker";

function renderSelected(values: string, authScope = "caller-one", source = fixtureSource) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = render(
    <QueryClientProvider client={queryClient}>
      <RelationshipPicker
        sources={[source]}
        authScope={authScope}
        value={values}
        onChange={vi.fn()}
        ariaLabel="Selected relationships"
        multiple
      />
    </QueryClientProvider>,
  );
  return { ...view, queryClient };
}

describe("relationship picker restore", () => {
  it("deduplicates canonical values and restores a non-booking source in one request", async () => {
    const requests: string[] = [];
    server.use(
      http.get("/api/v2/relationship-fixtures", ({ request }) => {
        const ids = new URL(request.url).searchParams.get("ids") ?? "";
        requests.push(ids);
        return HttpResponse.json({
          FX42: { globalId: "FX42", name: "Target 42" },
          FX7: { globalId: "FX7", name: "Target 7" },
        });
      }),
    );

    renderSelected("fx0042,FX42,fx7");

    expect(await screen.findByText("Target 42")).toBeVisible();
    expect(screen.getByText("Target 7")).toBeVisible();
    expect(requests).toEqual(["FX42,FX7"]);
  });

  it("keeps restored values subscribed to cache updates and invalidation refreshes", async () => {
    let requestCount = 0;
    server.use(
      http.get("/api/v2/relationship-fixtures", () => {
        requestCount += 1;
        const name = requestCount === 1 ? "Target 42" : "Refreshed target 42";
        return HttpResponse.json({ FX42: { globalId: "FX42", name } });
      }),
    );
    const { queryClient } = renderSelected("FX42");

    expect(await screen.findByText("Target 42")).toBeVisible();
    act(() => {
      queryClient.setQueryData(
        relationshipPickerQueryKeys.option(
          fixtureSource.id,
          JSON.stringify([["caller-one", null], "caller-one"]),
          "FX42",
        ),
        {
          globalId: "FX42",
          name: "Updated target 42",
        },
      );
    });
    expect(await screen.findByText("Updated target 42")).toBeVisible();

    await act(async () => {
      await queryClient.invalidateQueries({
        queryKey: relationshipPickerQueryKeys.optionBatch(
          fixtureSource.id,
          JSON.stringify([["caller-one", null], "caller-one"]),
          ["FX42"],
        ),
      });
    });
    expect(await screen.findByText("Refreshed target 42")).toBeVisible();
    expect(requestCount).toBe(2);
  });

  it("uses a fresh selected cache entry without issuing a restore request", async () => {
    const request = vi.fn();
    const source = fixtureSource;
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    queryClient.setQueryData(
      relationshipPickerQueryKeys.option(
        fixtureSource.id,
        JSON.stringify([["caller-one", null], "caller-one"]),
        "FX42",
      ),
      {
        globalId: "FX42",
        name: "Cached target 42",
      },
    );
    server.use(
      http.get("/api/v2/relationship-fixtures", () => {
        request();
        return HttpResponse.json({ FX42: { globalId: "FX42", name: "Fetched target 42" } });
      }),
    );

    render(
      <QueryClientProvider client={queryClient}>
        <RelationshipPicker
          sources={[source]}
          authScope="caller-one"
          value="FX42"
          onChange={vi.fn()}
          ariaLabel="Selected relationships"
          multiple
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Cached target 42")).toBeVisible();
    expect(request).not.toHaveBeenCalled();
  });

  it("restores instruments with a sparse id=in list query", async () => {
    let requested: URL | undefined;
    server.use(
      http.get("/api/v2/instruments", ({ request }) => {
        requested = new URL(request.url);
        return HttpResponse.json({
          page: 1,
          limit: 20,
          hasNextPage: false,
          docs: [
            { id: 123, name: "Confocal microscope", globalId: "IN123" },
            { id: 456, name: "Orbital shaker", globalId: "IN456" },
          ],
        });
      }),
    );
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <RelationshipPicker
          sources={[relationshipSources.instruments]}
          value="in00123,IN456"
          onChange={vi.fn()}
          ariaLabel="Selected relationships"
          multiple
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Confocal microscope")).toBeVisible();
    expect(screen.getByText("Orbital shaker")).toBeVisible();
    expect(requested?.searchParams.get("where")).toBe("id=in=(123,456)");
    expect(requested?.searchParams.get("limit")).toBe("2");
    expect(requested?.searchParams.get("fields[instruments]")).toBe("id,name,globalId");
  });

  it("rejects malformed instruments restore documents", async () => {
    server.use(
      http.get("/api/v2/instruments", () =>
        HttpResponse.json({ docs: [{ id: 123, name: "Confocal microscope" }], page: 1, limit: 20, hasNextPage: false }),
      ),
    );
    await expect(
      relationshipSources.instruments.resolveMany?.(["IN123"], new AbortController().signal),
    ).rejects.toThrow("Relationship option response contains an incomplete instrument");
  });

  it("rejects an instrument whose global ID does not match its id", async () => {
    server.use(
      http.get("/api/v2/instruments", () =>
        HttpResponse.json({
          docs: [{ id: 123, name: "Confocal microscope", globalId: "IN999" }],
          page: 1,
          limit: 20,
          hasNextPage: false,
        }),
      ),
    );
    await expect(
      relationshipSources.instruments.resolveMany?.(["IN123"], new AbortController().signal),
    ).rejects.toThrow("Relationship option response contains an invalid instrument");
  });

  it("ignores valid instruments outside the requested restore IDs", async () => {
    server.use(
      http.get("/api/v2/instruments", () =>
        HttpResponse.json({
          page: 1,
          limit: 20,
          hasNextPage: false,
          docs: [
            { id: 123, name: "Confocal microscope", globalId: "IN123" },
            { id: 456, name: "Orbital shaker", globalId: "IN456" },
          ],
        }),
      ),
    );

    await expect(
      relationshipSources.instruments.resolveMany?.(["IN123"], new AbortController().signal),
    ).resolves.toEqual({ IN123: { id: 123, name: "Confocal microscope", globalId: "IN123" } });
  });

  it("chunks restores at 100 values even when a saved selector contains many targets", async () => {
    const batches: string[][] = [];
    const source = { ...fixtureSource, batchSize: 500 };
    server.use(
      http.get("/api/v2/relationship-fixtures", ({ request }) => {
        const ids = new URL(request.url).searchParams.get("ids")?.split(",") ?? [];
        batches.push(ids);
        return HttpResponse.json(Object.fromEntries(ids.map((id) => [id, { globalId: id, name: id }])));
      }),
    );
    const values = Array.from({ length: 101 }, (_, index) => `FX${index + 1}`);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const wrapper = ({ children }: { children: React.ReactNode }) => (
      <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    );

    const { result } = renderHook(
      () =>
        useSelectedRelationshipOptions({
          sources: [source],
          values,
          labels: {},
        }),
      { wrapper },
    );

    await waitFor(() => expect(batches).toHaveLength(2));
    expect(batches.map((batch) => batch.length).sort((a, b) => a - b)).toEqual([1, 100]);
    expect(result.current.every((option) => option.restoreStatus === undefined)).toBe(true);
  });

  it("keeps malformed and unknown values visible without requesting them", async () => {
    const requested: string[] = [];
    server.use(
      http.get("/api/v2/relationship-fixtures", ({ request }) => {
        requested.push(new URL(request.url).searchParams.get("ids") ?? "");
        return HttpResponse.json({ FX1: { globalId: "FX1", name: "Target 1" } });
      }),
    );

    renderSelected("FXoops,OTHER42,FX1");

    expect(await screen.findByText("Target 1")).toBeVisible();
    expect(requested).toEqual(["FX1"]);
    expect(screen.getByText("FXoops")).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByText("OTHER42")).toBeVisible();
    expect(screen.getByText("OTHER42")).not.toHaveAttribute("aria-invalid");
  });

  it("shows a value whose document cannot become an option as a failed restore", async () => {
    server.use(
      http.get("/api/v2/relationship-fixtures", () =>
        HttpResponse.json({ FX42: { globalId: "FX42", name: "Target 42" } }),
      ),
    );
    const source = {
      ...fixtureSource,
      toOption: () => {
        throw new Error("Unexpected document");
      },
    };

    renderSelected("FX42", "caller-one", source);

    expect(await screen.findByText("common:relationshipPicker.restoreFailed")).toBeVisible();
  });

  it("marks selected chips busy while a batched restore is pending", async () => {
    let markStarted!: () => void;
    const started = new Promise<void>((resolve) => {
      markStarted = resolve;
    });
    server.use(
      http.get("/api/v2/relationship-fixtures", async () => {
        markStarted();
        await new Promise((resolve) => setTimeout(resolve, 150));
        return HttpResponse.json({ FX42: { globalId: "FX42", name: "Target 42" } });
      }),
    );
    renderSelected("FX42");

    await started;

    expect(screen.getByRole("toolbar")).toHaveAttribute("aria-busy", "true");
  });

  it("preserves missing values and reports source failures without exposing error details", async () => {
    server.use(
      http.get("/api/v2/relationship-fixtures", () =>
        HttpResponse.json({ FX42: { globalId: "FX42", name: "Target 42" } }),
      ),
    );
    const missingView = renderSelected("FX404,FX42");

    expect(await screen.findByText("Target 42")).toBeVisible();
    expect(await screen.findByText("common:relationshipPicker.unavailable")).toBeVisible();
    missingView.unmount();

    server.use(
      http.get("/api/v2/relationship-fixtures", () => HttpResponse.text("private endpoint error", { status: 500 })),
    );
    renderSelected("FX500", "caller-two");

    expect(await screen.findByText("common:relationshipPicker.restoreFailed")).toBeVisible();
    expect(screen.queryByText("private endpoint error")).not.toBeInTheDocument();
  });
});
