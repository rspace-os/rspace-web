import "@/modules/common/styles/index.css";
import { Form, getInput, useForm } from "@formisch/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import * as v from "valibot";
import { afterEach, describe, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { apiV2TokenHandler, OAUTH_TOKEN } from "@/__tests__/mocks/oauthTokenMocks";
import type { ListInstruments200 } from "@/modules/common/api/v2/generated/models/listInstruments200";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { RenderFields } from "@/modules/common/collection-form/RenderFields";
import type { ToOneRelationshipValue } from "@/modules/common/relationship-picker/types";
import { instrumentRelationshipSources } from "./instrumentRelationshipSource";
import "@/modules/common/collection-form/__tests__/i18n/collectionFormExamples";

type RemoteRelationshipDocument = {
  id: string;
  instrumentIds: ToOneRelationshipValue<number>[];
};

const remoteRelationshipConfig = resolveCollectionConfig<RemoteRelationshipDocument>({
  slug: "remote-relationship-field-test",
  idField: "id",
  labels: {
    singularKey: "collectionFormExamples:record",
    pluralKey: "collectionFormExamples:records",
  },
  useAsTitle: "id",
  defaultColumns: ["id"],
  fields: [
    { name: "id", type: "text", labelKey: "collectionFormExamples:fields.id", form: false },
    {
      name: "instrumentIds",
      type: "relationship",
      labelKey: "collectionFormExamples:fields.collaborators",
      relationTo: "instruments",
      hasMany: true,
    },
  ],
});

function instrumentReference(value: number): ToOneRelationshipValue<number> {
  return { relationTo: "instruments", value };
}

/** The JSON the form writes for these instrument IDs. */
function writtenInstruments(...ids: number[]) {
  return `"instrumentIds":${JSON.stringify(ids.map(instrumentReference))}`;
}

function RemoteRelationshipForm() {
  const remoteForm = useForm({
    schema: v.object({
      id: v.string(),
      instrumentIds: v.array(v.object({ relationTo: v.string(), value: v.number() })),
    }),
    initialInput: { id: "record-1", instrumentIds: [instrumentReference(1), instrumentReference(2)] },
  });

  return (
    <Form of={remoteForm} onSubmit={() => undefined}>
      <RenderFields
        fields={remoteRelationshipConfig.fields}
        form={remoteForm}
        relationshipSources={instrumentRelationshipSources}
      />
      <output aria-label="Form values">{JSON.stringify(getInput(remoteForm))}</output>
    </Form>
  );
}

afterEach(() => {
  cleanup();
});

describe("instrument relationship field", () => {
  test("renders, preserves, and removes remote has-many relationship selections", async () => {
    const requests: { url: URL; authorization: string | null }[] = [];
    const firstInstrument = { id: 1, name: "First instrument", globalId: "IN1" };
    const thirdInstrument = { id: 3, name: "Third instrument", globalId: "IN3" };
    const capture = (request: Request) => {
      requests.push({ url: new URL(request.url), authorization: request.headers.get("Authorization") });
    };

    worker.use(
      apiV2TokenHandler(),
      http.get("/api/v2/instruments", ({ request }) => {
        capture(request);
        const url = new URL(request.url);
        const where = url.searchParams.get("where");
        return HttpResponse.json<ListInstruments200>({
          docs: where === "id=in=(1,2)" ? [firstInstrument] : [thirdInstrument],
          limit: Number(url.searchParams.get("limit")),
          page: 1,
          hasNextPage: false,
        });
      }),
    );

    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <RemoteRelationshipForm />
      </QueryClientProvider>,
    );

    const values = page.getByRole("status", { name: "Form values" });
    await expect.element(page.getByText("First instrument")).toBeVisible();
    await expect.element(page.getByText("IN2 (unavailable)")).toBeVisible();
    await expect.element(values).toMatchTextContent(writtenInstruments(1, 2));

    await userEvent.type(page.getByRole("combobox", { name: "Collaborators" }), "Third");
    const thirdInstrumentOption = page.getByRole("option").filter({ hasText: "Third instrument" });
    const thirdInstrumentName = thirdInstrumentOption.getByText("Third instrument", { exact: true });
    await expect.element(thirdInstrumentName).toBeVisible();
    await userEvent.click(thirdInstrumentName);
    await expect.element(values).toMatchTextContent(writtenInstruments(1, 2, 3));

    const search = requests.find(({ url }) => url.searchParams.get("where") === "name=contains=Third");
    expect(search?.url.searchParams.get("where")).toBe("name=contains=Third");
    expect(search?.url.searchParams.get("fields[instruments]")).toBe("id,name,globalId");
    expect(search?.url.searchParams.get("limit")).toBe("20");
    expect(search?.authorization).toBe(`Bearer ${OAUTH_TOKEN}`);

    await userEvent.click(page.getByRole("button", { name: "Remove IN2 (unavailable)" }));
    await expect.element(values).toMatchTextContent(writtenInstruments(1, 3));
    await userEvent.click(page.getByRole("button", { name: "Remove First instrument" }));
    await expect.element(values).toMatchTextContent(writtenInstruments(3));
    await userEvent.click(page.getByRole("button", { name: "Remove Third instrument" }));
    await expect.element(values).toMatchTextContent(writtenInstruments());
  });
});
