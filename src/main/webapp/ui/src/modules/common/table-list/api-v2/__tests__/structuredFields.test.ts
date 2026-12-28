import * as v from "valibot";
import { describe, expect, it } from "vitest";
import type { CollectionConfig } from "@/modules/common/collection/config";
import { createApiV2CollectionAdapter } from "../adapter";
import type { ApiV2CollectionMetadata, ApiV2StructuredField } from "../metadata";

type RecordDocument = {
  id: string;
  title: string;
  rows: Record<string, unknown>[];
  owners: { relationTo: string; value: number }[];
};

const config = {
  slug: "records",
  idField: "id",
  useAsTitle: "title",
  defaultColumns: ["title", "rows", "owners"],
  labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
  fields: [
    { name: "id", type: "text", labelKey: "tableListExamples:fields.id" },
    { name: "title", type: "text", labelKey: "tableListExamples:fields.title" },
    {
      name: "rows",
      type: "array",
      labelKey: "tableListExamples:fields.score",
      list: { renderCell: () => null },
      fields: [
        {
          name: "dayOfWeek",
          type: "number",
          labelKey: "tableListExamples:fields.score",
          form: { descriptionKey: "tableListExamples:fields.titleDescription" },
        },
        {
          name: "details",
          type: "object",
          labelKey: "tableListExamples:fields.notes",
          fields: [
            {
              name: "roles",
              type: "array",
              labelKey: "tableListExamples:fields.collaborators",
              fields: [
                {
                  name: "role",
                  type: "select",
                  labelKey: "tableListExamples:fields.status",
                  options: [
                    { value: "OWNER", label: "Owner" },
                    { value: "BOOKER", label: "Booker" },
                  ],
                },
              ],
            },
          ],
        },
      ],
      form: { component: () => null },
    },
    {
      name: "owners",
      type: "relationship",
      labelKey: "tableListExamples:fields.collaborators",
      relationTo: "users",
      hasMany: true,
    },
  ],
} satisfies CollectionConfig<RecordDocument>;

const documentSchema = v.object({
  id: v.string(),
  title: v.string(),
  rows: v.array(v.record(v.string(), v.unknown())),
  owners: v.array(v.object({ relationTo: v.string(), value: v.number() })),
});

const rows: ApiV2StructuredField = {
  type: "array",
  nullable: true,
  readOnly: true,
  minRows: 1,
  maxRows: 7,
  fields: [
    {
      name: "dayOfWeek",
      type: "number",
      required: true,
      nullable: false,
      readOnly: false,
      defaultValue: 1,
      writeConstraints: { minimum: 1, maximum: 7 },
    },
    {
      name: "details",
      type: "object",
      required: false,
      nullable: true,
      readOnly: false,
      writeConstraints: {},
      fields: [
        {
          name: "label",
          type: "text",
          maximumLength: 12,
          readOnly: true,
          defaultValue: "Stored",
          writeConstraints: { pattern: "^[A-Z]", maxLength: 12 },
        },
        {
          name: "roles",
          type: "array",
          minRows: 0,
          maxRows: 3,
          writeConstraints: { minItems: 0, maxItems: 3 },
          fields: [
            { name: "enabled", type: "boolean", defaultValue: false },
            { name: "role", type: "select", options: ["OWNER", "BOOKER"] },
            { name: "expiresAt", type: "dateTime" },
          ],
        },
      ],
    },
  ],
};

/** The generated entry `tableMetadata.ts` writes for a Read component whose `rows` declares x-rspace-fields. */
function metadata(
  structuredFields: ApiV2CollectionMetadata<RecordDocument>["structuredFields"] = { rows },
): ApiV2CollectionMetadata<RecordDocument> {
  return {
    resourceName: "records",
    fields: ["id", "title", "rows", "owners"],
    structuredFields,
    sorting: { fields: ["title"], default: [], maximumFields: 5 },
    filtering: {
      selectors: { title: { fieldType: "text", operators: ["=contains="], wildcards: false } },
      limits: {
        maximumComparisons: 50,
        maximumLikeComparisons: 10,
        maximumNesting: 10,
        maximumArguments: 100,
        maximumWhereLength: 4096,
      },
    },
    runtimeFields: [],
    pagination: { defaultLimit: 20, maximumLimit: 100 },
  };
}

function adapter(supplied = metadata()) {
  return createApiV2CollectionAdapter({ config, documentSchema, metadata: supplied });
}

describe("declared structured fields", () => {
  it("resolves recursive Read metadata beside a named item reference for the custom editor", () => {
    const resolved = adapter();
    const rows = resolved.config.fields.find((entry) => entry.name === "rows");

    expect(rows).toMatchObject({
      type: "array",
      form: config.fields[2].form,
      nullable: true,
      readOnly: true,
      minRows: 1,
      maxRows: 7,
      capabilities: { sortable: false, filterOperators: [], supportsWildcards: false },
      fields: [
        {
          name: "dayOfWeek",
          type: "number",
          labelKey: "tableListExamples:fields.score",
          form: { descriptionKey: "tableListExamples:fields.titleDescription" },
          required: true,
          defaultValue: 1,
          writeConstraints: { minimum: 1, maximum: 7 },
        },
        {
          name: "details",
          type: "object",
          labelKey: "tableListExamples:fields.notes",
          nullable: true,
          fields: [
            {
              name: "label",
              type: "text",
              maximumLength: 12,
              readOnly: true,
              defaultValue: "Stored",
              writeConstraints: { pattern: "^[A-Z]", maxLength: 12 },
            },
            {
              name: "roles",
              type: "array",
              labelKey: "tableListExamples:fields.collaborators",
              minRows: 0,
              maxRows: 3,
              fields: [
                { name: "enabled", type: "boolean", defaultValue: false },
                {
                  name: "role",
                  type: "select",
                  labelKey: "tableListExamples:fields.status",
                  options: [
                    { value: "OWNER", label: "Owner" },
                    { value: "BOOKER", label: "Booker" },
                  ],
                },
                { name: "expiresAt", type: "dateTime" },
              ],
            },
          ],
        },
      ],
    });
    expect(resolved.config.fields.find((entry) => entry.name === "owners")).toMatchObject({
      type: "relationship",
      hasMany: true,
    });
    const state = {
      filters: { search: "", expression: null },
      sorting: [],
      page: { pageIndex: 0, pageSize: 20 },
      visibleFields: ["rows", "owners"] as const,
    };
    expect(resolved.toRequestParams(state).fields?.records).toBe("id,title,rows,owners");
    expect(() => resolved.toRequestParams({ ...state, sorting: [{ field: "rows", direction: "asc" }] })).toThrow(
      "Field is not sortable: rows",
    );
    expect(() =>
      resolved.toRequestParams({
        ...state,
        filters: { search: "", expression: { kind: "comparison", field: "rows", operator: "equals", value: "one" } },
      }),
    ).toThrow("Field is not filterable: rows");
  });

  it("accepts a generated readonly enum write constraint", () => {
    // `satisfies` is the check: generated metadata is `as const`, so its enum is a readonly tuple.
    const generated = {
      type: "object",
      nullable: false,
      readOnly: false,
      fields: [{ name: "kind", type: "select", options: ["A", "B"], writeConstraints: { enum: ["A", "B"] } }],
    } as const satisfies ApiV2StructuredField;
    expect(generated.fields[0].writeConstraints.enum).toEqual(["A", "B"]);
  });

  it("rejects configured structured fields with a missing extension or incompatible type", () => {
    expect(() => adapter(metadata({}))).toThrow("must declare x-rspace-fields");
    expect(() => adapter(metadata({ rows: { ...rows, type: "object" } }))).toThrow("has a different structured type");
  });

  describe("against configured children", () => {
    const rowsField = config.fields[2];
    const withRows = (overrides: Record<string, unknown>) =>
      ({
        ...config,
        fields: config.fields.map((field) => (field.name === "rows" ? { ...rowsField, ...overrides } : field)),
      }) as typeof config;
    const childrenOf = (field: unknown) => (field as { fields: Record<string, unknown>[] }).fields;
    const resolvedRows = (supplied: typeof config) =>
      createApiV2CollectionAdapter({ config: supplied, documentSchema, metadata: metadata() }).config.fields.find(
        (entry) => entry.name === "rows",
      );

    it("keeps the API's constraints over a configured child that loosens them", () => {
      const loosened = withRows({
        fields: [
          {
            name: "dayOfWeek",
            type: "number",
            labelKey: "tableListExamples:fields.score",
            required: false,
            writeConstraints: { minimum: 0, maximum: 99 },
          },
          {
            name: "details",
            type: "object",
            labelKey: "tableListExamples:fields.notes",
            fields: [{ name: "label", type: "text", labelKey: "tableListExamples:fields.title", maximumLength: 100 }],
          },
        ],
      });

      const [dayOfWeek, details] = childrenOf(resolvedRows(loosened));
      expect(dayOfWeek).toMatchObject({ required: true, writeConstraints: { minimum: 1, maximum: 7 } });
      expect(childrenOf(details)[0]).toMatchObject({
        name: "label",
        labelKey: "tableListExamples:fields.title",
        maximumLength: 12,
      });
    });

    it("rejects an unpublished option in a nested select", () => {
      const stale = withRows({
        fields: [
          {
            name: "details",
            type: "object",
            fields: [
              {
                name: "roles",
                type: "array",
                fields: [{ name: "role", type: "select", options: [{ value: "RETIRED", label: "Retired" }] }],
              },
            ],
          },
        ],
      });

      expect(() => resolvedRows(stale)).toThrow(
        "Select field rows.details.roles.role offers values the API does not publish: RETIRED",
      );
    });

    it("takes only the label of a configured child whose type differs", () => {
      const retyped = withRows({
        fields: [{ name: "dayOfWeek", type: "text", labelKey: "tableListExamples:fields.title", maximumLength: 5 }],
      });
      const [dayOfWeek] = childrenOf(resolvedRows(retyped));

      expect(dayOfWeek).toMatchObject({ type: "number", labelKey: "tableListExamples:fields.title" });
      expect(dayOfWeek).not.toHaveProperty("maximumLength");
    });

    it("rejects a configured child the API does not declare", () => {
      const misspelt = withRows({
        fields: [{ name: "dayOfWeak", type: "number", labelKey: "tableListExamples:fields.score" }],
      });

      expect(() => resolvedRows(misspelt)).toThrow(
        "Collection config fields are not declared by the API: rows.dayOfWeak",
      );
    });

    it("keeps a configured child's read-only flag, and its default and row bounds where the API declares none", () => {
      const configured = withRows({
        fields: [
          { name: "dayOfWeek", type: "number", labelKey: "tableListExamples:fields.score", readOnly: true },
          {
            name: "details",
            type: "object",
            labelKey: "tableListExamples:fields.notes",
            defaultValue: { label: "Configured" },
            fields: [
              {
                name: "roles",
                type: "array",
                labelKey: "tableListExamples:fields.collaborators",
                minRows: 2,
                fields: [],
              },
            ],
          },
        ],
      });
      // The API declares no minimum row count for roles.
      const unbounded = structuredClone(rows);
      delete childrenOf(childrenOf(unbounded)[1])[1].minRows;
      const resolved = createApiV2CollectionAdapter({
        config: configured,
        documentSchema,
        metadata: metadata({ rows: unbounded }),
      }).config.fields.find((entry) => entry.name === "rows");

      const [dayOfWeek, details] = childrenOf(resolved);
      expect(dayOfWeek).toMatchObject({ readOnly: true, defaultValue: 1 });
      expect(details).toMatchObject({ defaultValue: { label: "Configured" } });
      expect(childrenOf(details)[1]).toMatchObject({ name: "roles", minRows: 2, maxRows: 3 });
    });

    it("keeps a field the configuration marks read-only read-only", () => {
      const writable = { ...rows, readOnly: false };
      const resolved = createApiV2CollectionAdapter({
        config: withRows({ readOnly: true }),
        documentSchema,
        metadata: metadata({ rows: writable }),
      }).config.fields.find((entry) => entry.name === "rows");

      expect(resolved).toMatchObject({ readOnly: true });
    });

    it("rejects a scalar configuration for a field the API declares as structured", () => {
      expect(() => adapter(metadata({ rows, title: rows }))).toThrow(
        "Collection config field title must use type array",
      );
    });
  });
});
