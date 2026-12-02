import type { OpenApiDocument } from "orval";
import { describe, expect, it } from "vitest";
import { resolveComponent } from "./openapi.ts";
import { fixture } from "./test-helper.ts";

describe("resolveComponent", () => {
  const document: OpenApiDocument = fixture({ components: { schemas: { Never: false } } });

  it("resolves a reference to a boolean schema to that boolean", () => {
    expect(resolveComponent(document, { $ref: "#/components/schemas/Never" }, "schemas")).toBe(false);
  });

  it("rejects a reference to a missing component", () => {
    expect(() => resolveComponent(document, { $ref: "#/components/schemas/Gone" }, "schemas")).toThrow(
      "Missing reference #/components/schemas/Gone",
    );
  });
});
