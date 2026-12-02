import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { MutationInvalidatesContext, OpenApiDocument } from "orval";
import { describe, expect, it } from "vitest";
import { orvalOperationName, orvalQueryKeyName, parseOpenApiDocument } from "../api-v2-valibot/openapi.ts";
import { fixture } from "../api-v2-valibot/test-helper.ts";
import { invalidatedKeyCalls, invalidatedPrefixes, mutationOptionsSource } from "./generatedInvalidations";
import { buildInvalidationRules, getOperations } from "./index";

/**
 * The context Orval passes to a function-valued `mutationInvalidates`, copied by hand from Orval's
 * `getMutationInvalidatesContext` (one query key per query, as without infinite queries). Only the post-generation
 * test below checks the rules against Orval's real context and output.
 */
function contextOf(document: OpenApiDocument): MutationInvalidatesContext {
  const operations = getOperations(document).map(({ operationId, method, path, tags }) => ({
    operationId,
    operationName: orvalOperationName(operationId),
    verb: method,
    path,
    pathParams: [...path.matchAll(/\{(\w+)\}/g)].map((match) => match[1]),
    tags: tags ?? [],
  }));
  return {
    mutations: operations.filter((operation) => !["get", "head", "options"].includes(operation.verb)),
    queries: operations
      .filter((operation) => operation.verb === "get")
      .map((operation) => ({ ...operation, queryKeys: [operation.operationName] })),
  };
}

const document = fixture({
  paths: {
    "/api/v2/bookings": {
      get: { operationId: "listBookings", tags: ["Bookings"] },
      post: { operationId: "createBooking", tags: ["Bookings"] },
    },
    "/api/v2/bookings/count": { get: { operationId: "countBookings", tags: ["Bookings"] } },
    "/api/v2/bookings/{id}": {
      get: { operationId: "getBooking", tags: ["Bookings"] },
      patch: { operationId: "updateBooking", tags: ["Bookings"] },
    },
    "/api/v2/bookings/{id}/access": { get: { operationId: "getBookingAccess", tags: ["Access"] } },
    "/api/v2/bookings/{id}/audit": { get: { operationId: "listBookingAuditEvents", tags: ["Audit"] } },
    "/api/v2/bookings/{id}/access/grantees": { get: { operationId: "searchBookingAccessGrantees", tags: ["Access"] } },
    "/api/v2/booking-settings": { get: { operationId: "listBookingSettings", tags: ["Bookings"] } },
    "/api/v2/booking-configurations": { get: { operationId: "listBookingConfigurations", tags: ["Bookings"] } },
    "/api/v2/catalogue": { get: { operationId: "searchCatalogue", tags: ["AB Widget"] } },
  },
});

describe("resource invalidation", () => {
  it("invalidates list/count and the affected record, access and audit without crossing resource names", () => {
    expect(buildInvalidationRules()(contextOf(document))).toEqual([
      { onMutations: ["createBooking"], invalidates: [{ query: "listBookings" }, { query: "countBookings" }] },
      {
        onMutations: ["updateBooking"],
        invalidates: [
          { query: "listBookings" },
          { query: "countBookings" },
          { query: "getBooking", params: ["id"] },
          { query: "getBookingAccess", params: ["id"] },
          { query: "listBookingAuditEvents", params: ["id"] },
        ],
      },
    ]);
  });
  it("merges cross-resource targets and rejects unknown operations", () => {
    const rules = buildInvalidationRules([
      { onMutations: ["updateBooking"], invalidates: [{ query: "searchCatalogue" }] },
    ])(contextOf(document));
    expect(rules[1].invalidates).toContainEqual({ query: "searchCatalogue" });
    const broad = buildInvalidationRules([{ onMutations: ["updateBooking"], invalidates: [{ query: "getBooking" }] }])(
      contextOf(document),
    );
    expect(broad[1].invalidates).toContainEqual({ query: "getBooking" });
    const overlapping = buildInvalidationRules([
      {
        onMutations: ["updateBooking"],
        invalidates: [{ query: "getBooking", params: ["id"] }, { query: "listBookings" }],
      },
    ])(contextOf(document));
    expect(overlapping[1].invalidates).toHaveLength(5);
    const twoKeys = buildInvalidationRules([
      { onMutations: ["updateBooking"], invalidates: [{ query: "getBooking", params: ["parentId"] }] },
    ])(contextOf(document));
    expect(
      twoKeys[1].invalidates.filter((target) => typeof target !== "string" && target.query === "getBooking"),
    ).toEqual([
      { query: "getBooking", params: ["id"] },
      { query: "getBooking", params: ["parentId"] },
    ]);
    expect(() => buildInvalidationRules([{ onMutations: ["unknown"], invalidates: [] }])(contextOf(document))).toThrow(
      "Unknown mutation",
    );
    expect(() =>
      buildInvalidationRules([{ onMutations: ["updateBooking"], invalidates: [{ query: "unknown" }] }])(
        contextOf(document),
      ),
    ).toThrow("Unknown query");
  });
});

function sources(directory: string): string[] {
  return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const path = resolve(directory, entry.name);
    if (entry.isDirectory()) return ["models", "valibot"].includes(entry.name) ? [] : sources(path);
    return path.endsWith(".ts") ? [readFileSync(path, "utf8")] : [];
  });
}

// Run after generation, against either the committed client or a scratch client.
it("invalidates exactly each rule's queries from every generated mutation", async () => {
  const root = resolve(process.env.API_V2_CONFIG_TEST_ROOT ?? ".");
  const spec = parseOpenApiDocument(
    readFileSync(resolve(root, "src/modules/common/api/v2/openapi.generated.json"), "utf8"),
  );
  const { crossResourceInvalidation } = await import("../../src/modules/common/api/v2/crossResourceInvalidation");
  const context = contextOf(spec);
  const rules = buildInvalidationRules(crossResourceInvalidation)(context);
  expect(rules.map((rule) => rule.onMutations[0])).toEqual(context.mutations.map((mutation) => mutation.operationName));
  const generated = sources(resolve(root, "src/modules/common/api/v2/generated")).join("\n");
  for (const rule of rules) {
    const options = mutationOptionsSource(generated, rule.onMutations[0]);
    expect(options, rule.onMutations[0]).toBeDefined();
    const invalidated = invalidatedKeyCalls(options ?? "");
    const prefixes = invalidatedPrefixes(options ?? "");
    const targets = rule.invalidates.map((target) => {
      const { query, params = [] } = typeof target === "string" ? { query: target } : target;
      const args = Array.isArray(params) ? params : Object.values(params);
      const path = context.queries.find((candidate) => candidate.queryKeys.includes(query))?.path ?? "";
      return { query, args, path };
    });
    const broad = targets.filter(({ args, path }) => args.length === 0 && path.includes("{"));
    expect(invalidated.sort(), rule.onMutations[0]).toEqual(
      targets
        .filter((target) => !broad.includes(target))
        .map(
          ({ query, args }) =>
            `${orvalQueryKeyName(query)}(${args.map((arg) => (typeof arg === "string" ? `variables.${arg}` : JSON.stringify(arg.literal))).join(", ")})`,
        )
        .sort(),
    );
    expect(prefixes.sort(), rule.onMutations[0]).toEqual(
      broad.map(({ path }) => path.slice(0, path.indexOf("{"))).sort(),
    );
  }
});
