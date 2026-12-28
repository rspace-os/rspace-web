import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { metadataFixture } from "../../__tests__/fixtures/apiV2Metadata";
import { fakeCollectionResource } from "../../__tests__/fixtures/apiV2Resources";
import { hazardClassDefinition } from "../../__tests__/fixtures/tableList";
import { useApiV2RuntimeFields } from "../queries";

const resource = fakeCollectionResource("instruments");
const metadata = metadataFixture<{ id: number; name: string }>({
  resourceName: "instruments",
  fields: ["id", "name"],
  runtimeFields: [
    {
      namespace: "customFields",
      catalog: "/api/v2/instruments/fields/customFields",
      responseField: "customFields",
      filterable: true,
      columnSelectable: true,
      sortable: false,
      maximumProjections: 2,
      catalogDefaultLimit: 50,
      catalogMaximumLimit: 200,
      catalogMaximumIds: 50,
      via: "",
    },
  ],
});
const catalog = (fields: unknown[]) => HttpResponse.json({ fields, hasMore: false, page: 1, limit: 50 });

describe("useApiV2RuntimeFields", () => {
  it("ignores a catalogue that moves to an unpublished URL without requesting it", async () => {
    const user = userEvent.setup();
    const catalogRequests = vi.fn();
    server.use(
      http.get("/api/v2/replacement-fields", () => {
        catalogRequests();
        return catalog([]);
      }),
    );
    function SelectionHarness() {
      const [selected, setSelected] = useState(false);
      const [replacement, setReplacement] = useState(false);
      const fields = useApiV2RuntimeFields({
        resource: resource,
        selectors: selected ? ["customFields.SF104"] : [],
        metadata: {
          ...metadata,
          runtimeFields: metadata.runtimeFields?.map((namespace) => ({
            ...namespace,
            catalog: replacement ? "/api/v2/replacement-fields" : namespace.catalog,
          })),
        },
        request: { authScope: 1 },
      });
      return (
        <>
          <button
            type="button"
            onClick={() => {
              fields.selectRuntimeField("customFields", hazardClassDefinition);
              setSelected(true);
            }}
          >
            {"Select definition"}
          </button>
          <button type="button" onClick={() => setReplacement(true)}>
            {"Change catalogue"}
          </button>
          <output>{fields.error ? "catalog error" : fields.missing.join(",")}</output>
        </>
      );
    }
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <SelectionHarness />
      </QueryClientProvider>,
    );
    await user.click(await screen.findByRole("button", { name: "Select definition" }));
    expect(screen.getByRole("status")).toBeEmptyDOMElement();
    await user.click(screen.getByRole("button", { name: "Change catalogue" }));
    await waitFor(() => expect(screen.getByRole("status")).toBeEmptyDOMElement());
    expect(catalogRequests).not.toHaveBeenCalled();
  });
});
