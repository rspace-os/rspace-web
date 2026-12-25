import { describe, expect, it, vi } from "vitest";
import type { ApiV2RuntimeFieldParams } from "@/modules/common/api/v2/apiV2Resources";
import { hazardClassDefinition } from "../../__tests__/fixtures/tableList";
import {
  bindRuntimeFieldCatalog,
  bindRuntimeFieldSearch,
  fetchRuntimeFieldDefinitions,
  type RuntimeFieldSearch,
  registeredRuntimeFieldCatalog,
  registeredRuntimeFieldSearches,
  runtimeFieldSearchQueryOptions,
  soleRuntimeFieldSearch,
} from "../runtimeFieldCatalog";

const namespace = {
  namespace: "customFields",
  catalog: "/api/v2/instruments/fields/customFields",
  catalogMaximumIds: 50,
};
const page = { fields: [hazardClassDefinition], totalFields: 1, hasMore: false, page: 1, limit: 50 };
const emptyPage = { fields: [], totalFields: 0, hasMore: false, page: 1, limit: 50 };

function fakeInstruments(
  request: (namespace: string, params?: ApiV2RuntimeFieldParams, options?: RequestInit) => Promise<unknown>,
) {
  return {
    name: "instruments",
    runtimeFieldNamespaces: ["customFields"],
    runtimeFields: { queryKey: () => [], request },
  };
}

function fakeResource(
  request: (namespace: string, params?: ApiV2RuntimeFieldParams, options?: RequestInit) => Promise<unknown>,
) {
  const catalog = bindRuntimeFieldCatalog(fakeInstruments(request), namespace);
  if (!catalog) throw new Error("The fake resource publishes customFields");
  return catalog;
}

describe("runtime field catalog binding", () => {
  it("binds only a namespace the resource publishes", () => {
    const resource = fakeInstruments(async () => emptyPage);
    expect(bindRuntimeFieldCatalog(resource, { ...namespace, namespace: "target.customFields" })?.resourceName).toBe(
      "instruments",
    );
    expect(
      bindRuntimeFieldCatalog(resource, {
        ...namespace,
        namespace: "extraFields",
        catalog: "/api/v2/instruments/fields/extraFields",
      }),
    ).toBeUndefined();
  });

  it.each([
    "https://example.invalid/api/v2/instruments/fields/customFields",
    "/api/v2/records/fields/customFields",
    "/api/v2/instruments/fields/customFields?next=/api/v2/records",
    "/api/v2/instruments/fields/extraFields",
  ])("does not bind a catalog route the resource does not serve: %s", (catalog) => {
    expect(
      bindRuntimeFieldCatalog(
        fakeInstruments(async () => emptyPage),
        { ...namespace, catalog },
      ),
    ).toBeUndefined();
  });

  it("finds the registered resource that publishes a catalog route", () => {
    const catalog = "/api/v2/instruments/fields/extraFields";
    expect(
      registeredRuntimeFieldCatalog({ namespace: "extraFields", catalog, catalogMaximumIds: 50 })?.queryKey({
        ids: "SF1",
      }),
    ).toEqual([catalog, { ids: "SF1" }]);
    expect(
      registeredRuntimeFieldCatalog({
        namespace: "otherFields",
        catalog: "/api/v2/instruments/fields/otherFields",
        catalogMaximumIds: 50,
      }),
    ).toBeUndefined();
    expect(
      registeredRuntimeFieldCatalog({
        namespace: "customFields",
        catalog: "/api/v2/users/fields/customFields",
        catalogMaximumIds: 50,
      }),
    ).toBeUndefined();
    expect(
      registeredRuntimeFieldCatalog({
        namespace: "customFields",
        catalog: "https://example.invalid/api/v2/instruments/fields/customFields",
        catalogMaximumIds: 50,
      }),
    ).toBeUndefined();
  });
});

describe("runtime field search binding", () => {
  it("requests each distinct published catalog namespace once and drops the rest", () => {
    const request = vi.fn(async () => ({}));
    const search = bindRuntimeFieldSearch(
      {
        name: "instruments",
        runtimeFieldNamespaces: ["customFields", "extraFields"],
        runtimeFieldSearch: { queryKey: () => [], request },
      },
      ["customFields", "target.customFields", "otherFields", "extraFields"],
    );
    expect(search?.namespaces).toEqual(["customFields", "extraFields"]);
    void search?.request({ q: "cab", limit: 20 });
    expect(request).toHaveBeenCalledWith(
      { q: "cab", limit: 20, namespace: ["customFields", "extraFields"] },
      undefined,
    );
  });

  it("requests the published namespaces in the resource's order, whatever order they were asked in", () => {
    const request = vi.fn(async () => ({}));
    const search = bindRuntimeFieldSearch(
      {
        name: "instruments",
        runtimeFieldNamespaces: ["customFields", "extraFields"],
        runtimeFieldSearch: { queryKey: () => [], request },
      },
      ["extraFields", "customFields"],
    );
    expect(search?.namespaces).toEqual(["customFields", "extraFields"]);
    void search?.request({ q: "cab" });
    expect(request).toHaveBeenCalledWith({ q: "cab", namespace: ["customFields", "extraFields"] }, undefined);
  });

  it("groups registered sources by resource and skips unregistered routes", () => {
    const sources = [
      { namespace: "customFields", catalog: "/api/v2/instruments/fields/customFields" },
      { namespace: "target.customFields", catalog: "/api/v2/instruments/fields/customFields" },
      { namespace: "extraFields", catalog: "/api/v2/instruments/fields/extraFields" },
      { namespace: "customFields", catalog: "/api/v2/users/fields/customFields" },
    ];
    const searches = registeredRuntimeFieldSearches(sources);
    expect(searches).toHaveLength(1);
    expect(searches[0].sources).toEqual(sources.slice(0, 3));
    expect(searches[0].search.queryKey({ q: "cab" })).toEqual([
      "/api/v2/instruments/fields",
      { q: "cab", namespace: ["customFields", "extraFields"] },
    ]);
  });

  it("rejects sources served by more than one resource", () => {
    const search = { resourceName: "instruments", namespaces: [], queryKey: () => [], request: async () => ({}) };
    expect(soleRuntimeFieldSearch([])).toBeUndefined();
    expect(() =>
      soleRuntimeFieldSearch([
        { search, sources: [] },
        { search: { ...search, resourceName: "users" }, sources: [] },
      ]),
    ).toThrow("instruments, users");
  });

  describe("selecting each source's fields from the search response", () => {
    const extraDefinition = { ...hazardClassDefinition, id: "SF9", selector: "extraFields.SF9" };
    const search: RuntimeFieldSearch = {
      resourceName: "instruments",
      namespaces: ["customFields", "extraFields"],
      queryKey: () => [],
      request: async () => ({}),
    };
    const select = (body: unknown) =>
      runtimeFieldSearchQueryOptions(
        { search, sources: [{ namespace: "customFields" }, { namespace: "target.extraFields" }] },
        { q: "cab" },
        true,
      ).select?.(body);

    it("decodes each requested namespace, including a truncated catalog", () => {
      const options = select({
        catalogs: {
          customFields: { fields: [hazardClassDefinition], hasMore: true, page: 1, limit: 20 },
          extraFields: { ...page, limit: 20, fields: [extraDefinition] },
        },
      });
      expect(options).toEqual([
        { namespace: "customFields", definition: hazardClassDefinition },
        { namespace: "target.extraFields", definition: extraDefinition },
      ]);
    });

    it("rejects a response missing a requested namespace", () => {
      expect(() => select({ catalogs: { customFields: page } })).toThrow("has no extraFields catalog");
    });
  });
});

describe("fetchRuntimeFieldDefinitions", () => {
  it("rejects a catalog entry with an unknown operator", async () => {
    const resource = fakeResource(async () => ({
      ...page,
      fields: [{ ...hazardClassDefinition, operators: ["=regex="] }],
    }));
    await expect(fetchRuntimeFieldDefinitions(resource, ["SF1"])).rejects.toThrow(
      "Validation failed: fields.0.operators.0",
    );
  });

  // Field ids go unescaped into `where` and `fields[...]`.
  it.each(["SF1;name==x", "a,b", "x y"])("rejects a catalog entry whose id is %j", async (id) => {
    const resource = fakeResource(async () => ({ ...page, fields: [{ ...hazardClassDefinition, id }] }));
    await expect(fetchRuntimeFieldDefinitions(resource, ["SF1"])).rejects.toThrow("Validation failed: fields.0.id");
  });

  it("rejects a catalog whose ID limit is not a positive integer", async () => {
    const request = vi.fn(async () => emptyPage);
    const catalog = bindRuntimeFieldCatalog(fakeInstruments(request), { ...namespace, catalogMaximumIds: 0 });
    if (!catalog) throw new Error("The fake resource publishes customFields");
    await expect(fetchRuntimeFieldDefinitions(catalog, ["SF1"])).rejects.toThrow();
    expect(request).not.toHaveBeenCalled();
  });

  it("requests only the IDs with the caller's signal, without following redirects", async () => {
    const request = vi.fn(async () => emptyPage);
    const { signal } = new AbortController();
    await expect(fetchRuntimeFieldDefinitions(fakeResource(request), ["SF104", "SF108"], { signal })).resolves.toEqual(
      [],
    );
    expect(request).toHaveBeenCalledWith("customFields", { ids: "SF104,SF108" }, { signal, redirect: "error" });
  });

  it("hydrates saved definitions in batches within the published ID limit", async () => {
    const requested: string[][] = [];
    const resource = fakeResource(async (_namespace, params) => {
      const ids = String(params?.ids).split(",");
      requested.push(ids);
      return {
        ...page,
        fields: ids.map((id) => ({ ...hazardClassDefinition, id, selector: `customFields.${id}` })).reverse(),
        totalFields: ids.length,
      };
    });
    const ids = Array.from({ length: 51 }, (_, index) => `SF${index + 1}`);
    const fields = await fetchRuntimeFieldDefinitions(resource, ids);
    expect(requested.map((batch) => batch.length)).toEqual([50, 1]);
    expect(fields.map((field) => field.id)).toEqual(ids);
  });
});
