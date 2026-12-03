import * as v from "valibot";
import { describe, expectTypeOf, it } from "vitest";
import type { CollectionConfig, ResolvedFieldConfig } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { metadataFixture } from "../../__tests__/fixtures/apiV2Metadata";
import { fakeCollectionResource } from "../../__tests__/fixtures/apiV2Resources";
import { useApiV2TableList } from "../../hooks/useApiV2TableList";
import { usePersistedTableList, useTableList } from "../../hooks/useTableList";
import { tableViewDescriptor } from "../../persistence";
import { TableList } from "../../TableList";
import type { ApiV2Row, FixedGuarantee, Single } from "../requestParams";

// Type fixtures: `pnpm tsc` checks them. Hook calls sit in functions that are never invoked.

const documentSchema = v.object({ id: v.number(), name: v.string(), a: v.string(), b: v.string(), c: v.string() });
type Doc = v.InferOutput<typeof documentSchema>;
const resource = fakeCollectionResource("rows");
type Resource = typeof resource;
const metadata = metadataFixture<Doc>({ resourceName: "rows", fields: ["id", "name", "a", "b", "c"] });
const base = {
  slug: "rows",
  labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
  defaultColumns: ["name"],
} as const;
const plainFields = [
  { name: "id", labelKey: "tableListExamples:fields.id", type: "number", list: false },
  { name: "name", labelKey: "tableListExamples:fields.title", type: "text" },
  { name: "b", labelKey: "tableListExamples:fields.owner", type: "text" },
  { name: "c", labelKey: "tableListExamples:fields.owner", type: "text" },
] as const;
const docs: readonly Doc[] = [];
const noFeatures = { filtering: false, sorting: false, pagination: false, columns: false } as const;
declare function typed<T>(): T;

describe("Single and FixedGuarantee", () => {
  it("guarantee only one literal name or one literal tuple", () => {
    expectTypeOf<Single<"id">>().toEqualTypeOf<"id">();
    expectTypeOf<Single<"id" | "a">>().toBeNever();
    expectTypeOf<Single<string>>().toBeNever();
    expectTypeOf<FixedGuarantee<{ readonly fixed: readonly ["a", "b"] }>>().toEqualTypeOf<"a" | "b">();
    expectTypeOf<FixedGuarantee<"visible">>().toBeNever();
    expectTypeOf<FixedGuarantee<{ fixed: readonly ("a" | "b")[] }>>().toBeNever();
    expectTypeOf<FixedGuarantee<{ fixed: readonly ["a"] } | { fixed: readonly ["b"] }>>().toBeNever();
    expectTypeOf<FixedGuarantee<{ fixed: readonly ["a"] | readonly ["b"] }>>().toBeNever();
    expectTypeOf<FixedGuarantee<"visible" | { fixed: readonly ["a"] }>>().toBeNever();
    expectTypeOf<FixedGuarantee<{ fixed: readonly ["a", "b" | "c"] }>>().toBeNever();
  });
});

describe("API v2 row types", () => {
  it("types renderers and rows on the id, the title and the fixed projection the request guarantees", () => {
    function guaranteedRows() {
      const extra = ["b", "c"] as const;
      const inline = useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  const read: [number, string, string] = [row.id, row.name, row.a];
                  return read.join();
                },
              },
            },
          ],
        },
        request: { projection: { fixed: ["a"] } },
      });
      expectTypeOf<NonNullable<(typeof inline.tableProps.rows)[number]>["a"]>().toEqualTypeOf<string>();

      const spread = useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: { renderCell: ({ row }) => [row.a, row.b, row.c].join() },
            },
          ],
        },
        request: { projection: { fixed: ["a", ...extra] } },
      });
      expectTypeOf<(typeof spread.tableProps.rows)[number]["c"]>().toEqualTypeOf<string>();

      const request = {
        projection: { fixed: ["a", "b"] as const },
        validateRows: (rows: readonly unknown[]) => void rows,
      };
      const separate = useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: { renderCell: ({ row }) => row.a.concat(row.b) },
            },
          ],
        },
        request,
      });
      expectTypeOf<(typeof separate.tableProps.rows)[number]["b"]>().toEqualTypeOf<string>();
    }
    expectTypeOf(guaranteedRows).toBeFunction();
  });
  it("keeps full documents for client, persisted, remote and direct tables", () => {
    function documentTables() {
      const documentConfig = {
        ...base,
        idField: "id",
        useAsTitle: "name",
        fields: [
          ...plainFields,
          {
            name: "a",
            labelKey: "tableListExamples:fields.owner",
            type: "text",
            list: { renderCell: ({ row }) => row.a.concat(row.b, row.c) },
          },
        ],
      } satisfies CollectionConfig<Doc>;
      const config = resolveCollectionConfig(documentConfig);
      const client = useTableList({ config, dataSource: { type: "client", rows: docs } });
      const persisted = usePersistedTableList({
        persistence: tableViewDescriptor(documentConfig, "discard"),
        config,
        dataSource: { type: "client", rows: docs },
      });
      const remote = useTableList({
        config,
        dataSource: { type: "remote", queryKey: ["rows"], fetch: async () => ({ rows: docs }) },
      });
      // As a client table states its configuration inline: the document still comes from the renderer's row.
      const inlineResolved = resolveCollectionConfig({
        ...base,
        idField: "id",
        useAsTitle: "name",
        listSearchableFields: ["name"],
        fields: [
          ...plainFields,
          {
            name: "a",
            labelKey: "tableListExamples:fields.owner",
            type: "text",
            list: { renderCell: ({ row }: { row: Doc }) => row.a.concat(row.b) },
          },
        ],
      } as const satisfies CollectionConfig<Doc>);
      expectTypeOf(inlineResolved.fields).toEqualTypeOf<readonly ResolvedFieldConfig<Doc>[]>();
      expectTypeOf(client.tableProps.rows).toEqualTypeOf<readonly Doc[]>();
      expectTypeOf(persisted.tableProps.rows).toEqualTypeOf<readonly Doc[]>();
      expectTypeOf(remote.tableProps.rows).toEqualTypeOf<readonly Doc[]>();
      return (
        <TableList config={config} rows={docs} getRowId={(row) => String(row.id)} features={noFeatures} status="idle" />
      );
    }
    expectTypeOf(documentTables).toBeFunction();
  });
  it("guarantees nothing from a widened fixed array", () => {
    function guaranteesNothing() {
      const widened: readonly ("a" | "b")[] = ["a", "b"];
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error a widened fixed array guarantees nothing
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
        request: { projection: { fixed: widened } },
      });
    }
    expectTypeOf(guaranteesNothing).toBeFunction();
  });
  it("rejects renderers that read fields the request does not guarantee", () => {
    function rejectedRenderers() {
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error `b` is outside the id, the title and the fixed projection
                  const b: string = row.b;
                  return b;
                },
              },
            },
          ],
        },
        request: { projection: { fixed: ["a"] } },
      });

      // Without a request nothing beyond the id and the title is selected for certain.
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error `a` is fixed only by a projection this call does not pass
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
      });

      const annotated: CollectionConfig<Doc> = { ...base, idField: "id", useAsTitle: "name", fields: plainFields };
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        // @ts-expect-error an annotation widens the id and the title, so a row guarantees neither
        config: annotated,
      });
    }
    expectTypeOf(rejectedRenderers).toBeFunction();
  });
  it("guarantees no id or title from a union of candidates", () => {
    function unionIds() {
      const idField: "id" | "a" = Math.random() > 0.5 ? "id" : "a";
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField,
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error either candidate may be the id
                  const id: number = row.id;
                  // @ts-expect-error either candidate may be the id
                  const a: string = row.a;
                  return `${id}${a}`;
                },
              },
            },
          ],
        },
      });
      useApiV2TableList<Doc, Resource, "id" | "a", "name">({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error an explicit union guarantees neither candidate
                  const id: number = row.id;
                  // @ts-expect-error an explicit union guarantees neither candidate
                  const a: string = row.a;
                  return `${id}${a}`;
                },
              },
            },
          ],
        },
      });
    }
    expectTypeOf(unionIds).toBeFunction();
  });
  it("guarantees no fixed field from a union of projections or tuple slots", () => {
    function unionProjections() {
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error a union of projections guarantees nothing
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
        request: { projection: typed<{ fixed: readonly ["a"] } | { fixed: readonly ["b"] }>() },
      });
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error a union of tuples guarantees nothing
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
        request: { projection: typed<{ fixed: readonly ["a"] | readonly ["b"] }>() },
      });
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error a visible or fixed projection guarantees nothing
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
        request: { projection: typed<"visible" | { fixed: readonly ["a"] }>() },
      });
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: {
          ...base,
          idField: "id",
          useAsTitle: "name",
          fields: [
            ...plainFields,
            {
              name: "a",
              labelKey: "tableListExamples:fields.owner",
              type: "text",
              list: {
                renderCell: ({ row }) => {
                  // @ts-expect-error a tuple with a union slot guarantees nothing
                  const a: string = row.a;
                  return a;
                },
              },
            },
          ],
        },
        request: { projection: typed<{ fixed: readonly ["a", "b" | "c"] }>() },
      });
    }
    expectTypeOf(unionProjections).toBeFunction();
  });
  it("requires the request that selects an explicit fixed projection type", () => {
    function explicitProjections() {
      const config = { ...base, idField: "id", useAsTitle: "name", fields: plainFields } as const;
      // @ts-expect-error a fixed projection type needs the request that selects it
      useApiV2TableList<Doc, Resource, "id", "name", typeof documentSchema, { fixed: readonly ["a"] }>({
        resource,
        documentSchema,
        metadata,
        config,
      });
      useApiV2TableList<Doc, Resource, "id", "name", typeof documentSchema, { fixed: readonly ["a"] }>({
        resource,
        documentSchema,
        metadata,
        config,
        // @ts-expect-error a fixed projection type needs the request that selects it
        request: {},
      });
    }
    expectTypeOf(explicitProjections).toBeFunction();
  });
  it("checks page configurations, annotated or resolved, against the request projection", () => {
    function pageRows() {
      const pageProjection = { fixed: ["a", "b"] } as const;
      type PageRow = ApiV2Row<Doc, "id", "name", typeof pageProjection>;
      const pageConfig = {
        ...base,
        idField: "id",
        useAsTitle: "name",
        fields: [
          ...plainFields,
          {
            name: "a",
            labelKey: "tableListExamples:fields.owner",
            type: "text",
            list: { renderCell: ({ row }) => row.a.concat(row.b) },
          },
        ],
      } satisfies CollectionConfig<Doc, "id", "name", PageRow>;
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        config: pageConfig,
        request: { projection: pageProjection },
      });
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        // @ts-expect-error the request guarantees less than the configuration's renderers read
        config: pageConfig,
        request: { projection: { fixed: ["a"] } },
      });
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        // @ts-expect-error the configuration's renderers read fields only a fixed projection guarantees
        config: pageConfig,
      });

      const shrunkProjection = { fixed: ["b"] } as const;
      ({
        ...base,
        idField: "id",
        useAsTitle: "name",
        fields: [
          ...plainFields,
          {
            name: "a",
            labelKey: "tableListExamples:fields.owner",
            type: "text",
            list: {
              renderCell: ({ row }) => {
                // @ts-expect-error `a` left the page's projection
                const a: string = row.a;
                return a;
              },
            },
          },
        ],
      }) satisfies CollectionConfig<Doc, "id", "name", ApiV2Row<Doc, "id", "name", typeof shrunkProjection>>;
      // An annotation or a resolved config hides the literal, so the hook option must still compare the row type.
      const annotated: CollectionConfig<Doc, "id", "name", PageRow> = pageConfig;
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        // @ts-expect-error an annotated configuration reads more than the request guarantees
        config: annotated,
        request: { projection: { fixed: ["a"] } },
      });
      const resolved = resolveCollectionConfig<Doc, "id", "name", PageRow>(pageConfig);
      useApiV2TableList({
        resource,
        documentSchema,
        metadata,
        // @ts-expect-error a resolved configuration reads more than the request guarantees
        config: resolved,
        request: { projection: { fixed: ["a"] } },
      });
    }
    expectTypeOf(pageRows).toBeFunction();
  });
});
