import { stripTypeScriptTypes } from "node:module";
import type { OpenApiDocument } from "orval";
import * as v from "valibot";
import { describe, expect, it } from "vitest";
import { generate as adapt } from "./generate.ts";
import { parseOpenApiDocument } from "./openapi.ts";
import { fixture, generate } from "./test-helper.ts";

type SecurityRequirement = NonNullable<OpenApiDocument["security"]>[number];

function document(schemas: Record<string, unknown>, paths: Record<string, unknown> = {}): OpenApiDocument {
  return fixture({ security: [{ bearerAuth: [] }], components: { schemas }, paths });
}
function compile(schemas: Record<string, unknown>): Record<string, v.GenericSchema> {
  const source = generate(document(schemas))
    .schemas.replace(/^import .*;$/gm, "")
    .replaceAll("export const", "const");
  return new Function(
    "v",
    `${stripTypeScriptTypes(source)}\nreturn {${Object.keys(schemas)
      .map((name) => `${name}: ${name}Schema`)
      .join(",")}}`,
  )(v);
}
function schema(fragment: unknown): v.GenericSchema {
  return compile({ Value: fragment }).Value;
}

describe("schema conversion", () => {
  it.each<[unknown, unknown, unknown]>([
    [{ type: "string" }, "x", 1],
    [{ type: "boolean" }, false, "false"],
    [{ type: "number" }, 1.5, "1"],
    [{ type: "integer" }, 1, 1.5],
    [{ type: "null" }, null, undefined],
    [{ type: ["string", "null"] }, null, 1],
    [{ type: ["integer", "string"] }, "one", false],
    [{ const: "fixed" }, "fixed", "other"],
    [{ const: false }, false, true],
    [{ const: null }, null, 0],
    [{ enum: ["a", "b"] }, "a", "c"],
    [{ enum: ["a", null] }, null, "c"],
    [{ type: "string", format: "date-time" }, "2026-11-07T12:00:00Z", "yesterday"],
    [{ type: "string", format: "date" }, "2026-11-07", "November"],
    [{ type: "string", format: "email" }, "a@example.com", "a"],
    [{ type: "string", format: "idn-email" }, "用户@例子.公司", 42],
    [{ type: "string", format: "uri" }, "https://example.org/a", "not a url"],
    [{ type: "string", format: "uri-reference" }, "relative/path", 1],
    [{ type: "string", minLength: 2 }, "ab", "a"],
    [{ type: "string", maxLength: 2 }, "ab", "abc"],
    [{ type: "string", pattern: "^a" }, "abc", "bcd"],
    [{ type: "number", minimum: 2 }, 2, 1],
    [{ type: "number", maximum: 2 }, 2, 3],
    [{ type: "number", exclusiveMinimum: 2 }, 2.1, 2],
    [{ type: "array", items: { type: "string" }, minItems: 1 }, ["a"], []],
    [{ type: "array", items: { type: "string" }, maxItems: 1 }, ["a"], ["a", "b"]],
    [{ type: "array", items: { type: "string" } }, ["a"], [1]],
  ])("validates rule %j", (fragment, valid, invalid) => {
    const value = schema(fragment);
    expect(v.safeParse(value, valid).success).toBe(true);
    expect(v.safeParse(value, invalid).success).toBe(false);
  });

  it("validates quoted members", () => {
    const value = schema({ type: "object", properties: { "odd-key": { type: "string" } }, required: ["odd-key"] });
    expect(v.safeParse(value, { "odd-key": "x" }).success).toBe(true);
    expect(v.safeParse(value, {}).success).toBe(false);
  });
  it("rejects prototype keys when parsing the document", () => {
    for (const member of ['"__proto__":{"type":"number"}', '"constructor":{"prototype":{"polluted":true}}'])
      expect(() => parseOpenApiDocument(`{"components":{"schemas":{"Value":{"properties":{${member}}}}}}`)).toThrow(
        "forbidden prototype property",
      );
  });
  it("keeps optional members optional and tolerates undeclared members", () => {
    const value = schema({
      type: "object",
      properties: { id: { type: "integer" }, name: { type: "string" } },
      required: ["id"],
      additionalProperties: false,
    });
    expect(v.safeParse(value, { id: 1 }).success).toBe(true);
    expect(v.safeParse(value, { id: 1, name: 3 }).success).toBe(false);
    expect(v.safeParse(value, { id: 1, added: true }).success).toBe(true);
  });
  it.each([true, { type: "string" }])(
    "preserves dictionary values with additionalProperties %j",
    (additionalProperties) => {
      for (const properties of [undefined, { id: { type: "integer" } }]) {
        const value = schema({
          type: "object",
          ...(properties ? { properties } : {}),
          additionalProperties,
        });
        const input = { ...(properties ? { id: 1 } : {}), arbitrary: "kept" };
        expect(v.parse(value, input)).toEqual(input);
        if (additionalProperties !== true) expect(v.safeParse(value, { arbitrary: 5 }).success).toBe(false);
      }
    },
  );
  it("merges allOf objects and references with required members", () => {
    const { Value } = compile({
      Base: {
        type: "object",
        properties: { id: { type: "integer" } },
        required: ["id"],
      },
      Value: {
        allOf: [
          { $ref: "#/components/schemas/Base" },
          {
            type: "object",
            properties: { name: { type: "string" } },
            required: ["name"],
          },
        ],
      },
    });
    expect(v.safeParse(Value, { id: 1, name: "a" }).success).toBe(true);
    expect(v.safeParse(Value, { id: 1 }).success).toBe(false);
  });
  it.each(["anyOf", "oneOf"])("converts %s to a union", (keyword) => {
    const value = schema({
      [keyword]: [{ type: "integer" }, { type: "string" }],
    });
    expect(v.safeParse(value, 1).success).toBe(true);
    expect(v.safeParse(value, "a").success).toBe(true);
    expect(v.safeParse(value, false).success).toBe(false);
  });
  it("handles direct and mutual cycles and noncyclic consumers", () => {
    const { Tree, Consumer } = compile({
      Consumer: { $ref: "#/components/schemas/Tree" },
      Tree: {
        type: "object",
        properties: {
          children: {
            type: "array",
            items: { $ref: "#/components/schemas/Branch" },
          },
        },
      },
      Branch: {
        type: "object",
        properties: {
          tree: { $ref: "#/components/schemas/Tree" },
          self: { $ref: "#/components/schemas/Branch" },
        },
      },
    });
    expect(v.safeParse(Tree, { children: [{ tree: { children: [] }, self: {} }] }).success).toBe(true);
    expect(v.safeParse(Consumer, { children: "bad" }).success).toBe(false);
  });
  it("ignores the documented annotations", () => {
    const value = schema({
      type: "integer",
      format: "int64",
      title: "x",
      description: "x",
      example: 1,
      examples: [1],
      default: 1,
      deprecated: true,
      readOnly: true,
      writeOnly: false,
      nullable: false,
      "x-rspace-fields": { arbitrary: true },
    });
    expect(v.safeParse(value, 1).success).toBe(true);
  });
  it.each(["not", "discriminator", "uniqueItems", "exclusiveMaximum", "minProperties", "unknownKeyword", "$defs"])(
    "rejects unsupported keyword %s",
    (key) => {
      expect(() => schema({ type: "string", [key]: {} })).toThrow(`Unsupported keyword ${key}`);
    },
  );
  it("rejects unsupported keywords nested below composition", () => {
    expect(() =>
      schema({
        allOf: [{ type: "object", properties: { name: { type: "string", not: {} } } }],
      }),
    ).toThrow("Unsupported keyword not");
  });
  it("rejects nullable true, unknown formats, missing refs and non-object allOf", () => {
    expect(() => schema({ nullable: true })).toThrow("nullable");
    expect(() => schema({ type: "string", format: "uuid" })).toThrow("Unsupported format");
    expect(() => schema({ $ref: "#/components/schemas/Missing" })).toThrow("Missing component");
    expect(() => schema({ allOf: [{ type: "string" }, { type: "object" }] })).toThrow("object members only");
    expect(() => schema({ allOf: [{ type: "string" }] })).not.toThrow();
  });
});

describe("operation registry", () => {
  it.each<[string, SecurityRequirement[] | undefined, SecurityRequirement[] | undefined, boolean, boolean]>([
    ["explicit browser-session override", [{ bearerAuth: [] }], [{ browserSession: [] }], true, false],
    ["inherited browser session", [{ browserSession: [] }], undefined, true, false],
    ["public override of browser session", [{ browserSession: [] }], [], false, true],
    ["bearer override of browser session", [{ browserSession: [] }], [{ bearerAuth: [] }], false, false],
    ["combined session and bearer requirement", undefined, [{ browserSession: [], bearerAuth: [] }], false, false],
    [
      "alternative session and bearer requirements",
      undefined,
      [{ browserSession: [] }, { bearerAuth: [] }],
      false,
      false,
    ],
    ["anonymous alternative to browser session", undefined, [{ browserSession: [] }, {}], false, false],
    ["inherited public security", [], undefined, false, true],
    ["default public security", undefined, undefined, false, true],
    ["inherited protected security", [{ bearerAuth: [] }], undefined, false, false],
  ])(
    "marks session-only and public operations from %s",
    (_name, topLevelSecurity, operationSecurity, isSessionOnly, isPublic) => {
      const spec = document(
        {},
        {
          "/": {
            post: {
              operationId: "mintToken",
              responses: {},
              ...(operationSecurity === undefined ? {} : { security: operationSecurity }),
            },
          },
        },
      );
      if (topLevelSecurity === undefined) delete spec.security;
      else spec.security = topLevelSecurity;
      const entry = generate(spec).operations.split('"mintToken": ')[1];
      expect(entry.startsWith("{session: true, ")).toBe(isSessionOnly);
      expect(entry.startsWith("{public: true, ")).toBe(isPublic);
    },
  );
  it("registers requests, JSON success statuses and media types", () => {
    const output = generate(
      document(
        { Value: { type: "string" } },
        {
          "/items": {
            parameters: [{ name: "page", in: "query", schema: { type: "integer" } }],
            post: {
              operationId: "create",
              requestBody: {
                content: {
                  "application/json": {
                    schema: { $ref: "#/components/schemas/Value" },
                  },
                },
              },
              responses: {
                200: {
                  content: {
                    "application/json": {
                      schema: { $ref: "#/components/schemas/Value" },
                    },
                    "application/vnd.test+json": {
                      schema: { $ref: "#/components/schemas/Value" },
                    },
                  },
                },
                201: {
                  content: {
                    "application/json": {
                      schema: { $ref: "#/components/schemas/Value" },
                    },
                  },
                },
                400: {
                  content: {
                    "application/json": { schema: { type: "string" } },
                  },
                },
              },
            },
          },
        },
      ),
    ).operations;
    expect(output).toContain('"create": {request: native.CreateBody');
    expect(output).toContain('"200":');
    expect(output).toContain('"201":');
    expect(output).toContain('"application/vnd.test+json": native.CreateResponse');
    expect(output).not.toContain('"400":');
  });
  it("rejects duplicate operation IDs and unsupported inline parameter and error-response schemas", () => {
    const operation = { operationId: "same", responses: {} };
    const duplicated = document({}, { "/": { get: operation, post: operation } });
    expect(() => generate(duplicated)).toThrow("Duplicate operationId");
    expect(() => adapt(duplicated, 'import * as v from "valibot";\n')).toThrow("Missing or duplicate operationId same");
    expect(() =>
      generate(
        document(
          {},
          {
            "/": {
              get: {
                operationId: "get",
                parameters: [{ name: "q", schema: { not: {} } }],
                responses: {},
              },
            },
          },
        ),
      ),
    ).toThrow("Unsupported keyword not");
    expect(() =>
      generate(
        document(
          {},
          {
            "/": {
              get: {
                operationId: "get",
                responses: {
                  400: {
                    content: {
                      "application/json": { schema: { type: "object", not: {} } },
                    },
                  },
                },
              },
            },
          },
        ),
      ),
    ).toThrow("Unsupported keyword not");
  });
});

it("does not silently drop union sibling validation", () => {
  expect(() => schema({ anyOf: [{ type: "string" }], maxLength: 5 })).toThrow("Unsupported union sibling maxLength");
});

describe("model type checks", () => {
  const checked = { type: "object", properties: { id: { type: "integer" } } };

  it("passes when Orval checks every component", () => {
    expect(() => generate(document({ Checked: checked }), { modelTypeChecks: true })).not.toThrow();
  });
  it("fails generation when Orval skips a component's checks", () => {
    const skipped = { type: "object", properties: { size: { type: "integer", default: 10 } } };
    expect(() => generate(document({ Checked: checked, Sized: skipped }), { modelTypeChecks: true })).toThrow(
      "Orval skipped the model type checks of Sized (the default of an optional property",
    );
  });
  it("fails generation when a component has no check", () => {
    const native = 'import * as v from "valibot";\nexport const Checked = v.object({});\n';
    expect(() => adapt(document({ Checked: checked }), native, { modelTypeChecks: true })).toThrow(
      "Missing model type checks for Checked",
    );
  });
  it("accepts a check that Biome puts on one line", () => {
    const native = [
      'import * as v from "valibot";',
      "export const Checked = v.object({});",
      "type SchemaModelTypeChecks = {",
      "  Checked: [Assert<Extends<A, B>>, Assert<Extends<B, A>>];",
      "};",
      "",
    ].join("\n");
    expect(() => adapt(document({ Checked: checked }), native, { modelTypeChecks: true })).not.toThrow();
    const later = native.replace("  Checked: [", "  Other: [").concat("type Later = {\n  Checked: [A];\n};\n");
    expect(() => adapt(document({ Checked: checked }), later, { modelTypeChecks: true })).toThrow(
      "Missing model type checks for Checked",
    );
  });
});
