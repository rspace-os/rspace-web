import { HttpResponse, http } from "msw";
import { server } from "@/__tests__/mswServer";
import type { ListInstruments200 } from "@/modules/common/api/v2/generated/models/listInstruments200";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";

const instruments: ListInstruments200 = {
  docs: [{ id: 123, name: "Confocal microscope", globalId: "IN123" }],
  totalDocs: 1,
  limit: 20,
  page: 1,
  hasNextPage: false,
};
export function listInstruments(onRequest?: (url: URL) => void) {
  server.use(
    http.get("/api/v2/instruments", ({ request }) => {
      onRequest?.(new URL(request.url));
      return HttpResponse.json(instruments);
    }),
  );
}

export const fixtureSource: RelationshipSource = {
  id: "fixture-targets",
  globalIdPrefix: "FX",
  batchSize: 100,
  normalizeValue: (value) => {
    const match = /^FX(\d+)$/i.exec(value.trim());
    return match ? `FX${Number(match[1])}` : null;
  },
  search: async () => [],
  resolveMany: async (values, signal) => {
    const params = new URLSearchParams({ ids: values.join(",") });
    const response = await fetch(`/api/v2/relationship-fixtures?${params}`, {
      signal,
    });
    if (!response.ok) throw new Error(`Fixture restore failed (${response.status})`);
    return (await response.json()) as Readonly<Record<string, unknown | null>>;
  },
  ownsValue: (value) => /^FX\d+$/i.test(value.trim()),
  toOption: (document) => {
    const target = document as { globalId: string; name: string };
    return { value: target.globalId, label: target.name };
  },
};
