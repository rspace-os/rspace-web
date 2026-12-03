import { type FormStore, getInput, useForm } from "@formisch/react";
import { Temporal } from "@js-temporal/polyfill";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import * as v from "valibot";
import { afterEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { RenderFields } from "../RenderFields";
import type { FieldLayout } from "../RenderFields.types";

const fields = resolveCollectionConfig<{ enabled: boolean }>({
  slug: "records",
  idField: "enabled",
  useAsTitle: "enabled",
  defaultColumns: ["enabled"],
  labels: {
    singularKey: "collectionFormExamples:record",
    pluralKey: "collectionFormExamples:records",
  },
  fields: [
    {
      name: "enabled",
      type: "boolean",
      labelKey: "collectionFormExamples:fields.enabled",
      form: { descriptionKey: "collectionFormExamples:fields.titleDescription" },
    },
  ],
}).fields;

function CheckboxForm({ layout }: { layout: FieldLayout }) {
  const form = useForm({ schema: v.object({ enabled: v.boolean() }), initialInput: { enabled: false } });
  return <RenderFields fields={fields} form={form} layout={layout} />;
}

describe("checkbox field help", () => {
  it.each(["stacked", "inline"] as const)("explains a %s checkbox on focus without toggling it", async (layout) => {
    const user = userEvent.setup();
    const { container } = render(<CheckboxForm layout={layout} />);
    const checkbox = screen.getByRole("checkbox", { name: "collectionFormExamples:fields.enabled" });
    const help = screen.getByRole("button", { name: "common:collectionForm.fieldHelp" });

    expect(checkbox).toHaveAccessibleDescription("collectionFormExamples:fields.titleDescription");
    await user.tab();
    if (layout === "stacked") await user.tab();
    expect(help).toHaveFocus();
    expect(await screen.findByRole("tooltip")).toHaveTextContent("collectionFormExamples:fields.titleDescription");
    await user.click(help);
    expect(checkbox).not.toBeChecked();
    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("tooltip")).not.toBeInTheDocument());
    await expectAccessible(container);
  });
});

const dateTimeFields = resolveCollectionConfig<{ at: Temporal.Instant | string }>({
  slug: "records",
  idField: "at",
  useAsTitle: "at",
  defaultColumns: ["at"],
  labels: {
    singularKey: "collectionFormExamples:record",
    pluralKey: "collectionFormExamples:records",
  },
  fields: [{ name: "at", type: "dateTime", labelKey: "collectionFormExamples:fields.title" }],
}).fields;

function DateTimeForm({ at }: { at: Temporal.Instant | string }) {
  const form = useForm({
    schema: v.object({ at: v.union([v.instance(Temporal.Instant), v.string()]) }),
    initialInput: { at },
  });
  return (
    <>
      <RenderFields fields={dateTimeFields} form={form} layout="stacked" />
      <output aria-label="Form values">{JSON.stringify(getInput(form))}</output>
    </>
  );
}

describe("date-time field", () => {
  describe("in Europe/Berlin", () => {
    afterEach(() => {
      vi.restoreAllMocks();
    });
    const renderInBerlin = (at: Temporal.Instant | string) => {
      vi.spyOn(Temporal.Now, "timeZoneId").mockReturnValue("Europe/Berlin");
      render(<DateTimeForm at={at} />);
      return screen.getByLabelText("collectionFormExamples:fields.title");
    };
    const emitted = () => JSON.parse(screen.getByRole("status", { name: "Form values" }).textContent ?? "{}").at;

    it("shows a decoded instant as the local clock and emits wire text on change", () => {
      const input = renderInBerlin(Temporal.Instant.from("2026-08-17T10:30:00Z"));
      expect(input).toHaveValue("2026-08-17T12:30");

      fireEvent.change(input, { target: { value: "2026-08-18T09:15" } });

      expect(emitted()).toBe("2026-08-18T07:15:00.000Z");
    });

    it("shows wire text as the local clock cut to minutes", () => {
      expect(renderInBerlin("2026-08-17T10:30:59.999Z")).toHaveValue("2026-08-17T12:30");
    });

    it("shows the first 16 characters of text that is not an instant", () => {
      expect(renderInBerlin("2026-08-17T10:30:00")).toHaveValue("2026-08-17T10:30");
    });
  });
});

type ClearedDocument = { value: unknown };
const clearForms: { current?: FormStore } = {};

function ClearingForm({
  type,
  nullable,
  initial,
}: {
  type: "text" | "number" | "dateTime" | "select";
  nullable: boolean;
  initial: unknown;
}) {
  const form = useForm({ schema: v.object({ value: v.unknown() }), initialInput: { value: initial } });
  clearForms.current = form;
  const field =
    type === "select"
      ? { name: "value" as const, type, label: "Value", nullable, options: ["draft", "done"] }
      : { name: "value" as const, type, label: "Value", nullable };
  const { fields: cleared } = resolveCollectionConfig<ClearedDocument>({
    slug: "cleared",
    idField: "value",
    useAsTitle: "value",
    defaultColumns: ["value"],
    labels: { singularKey: "collectionFormExamples:record", pluralKey: "collectionFormExamples:records" },
    fields: [field],
  });
  return <RenderFields fields={cleared} form={form} />;
}

describe("clearing a field", () => {
  const clearControl = async (type: string) => {
    const user = userEvent.setup();
    if (type === "text") await user.clear(screen.getByRole("textbox", { name: "Value" }));
    if (type === "number") await user.clear(screen.getByRole("spinbutton", { name: "Value" }));
    if (type === "dateTime") fireEvent.change(screen.getByLabelText("Value"), { target: { value: "" } });
    if (type === "select")
      await user.click(screen.getByRole("button", { name: "common:collectionForm.actions.clear" }));
  };

  it.each([
    { type: "text", nullable: true, initial: "A", cleared: null },
    { type: "text", nullable: false, initial: "A", cleared: "" },
    { type: "number", nullable: true, initial: 4, cleared: null },
    { type: "number", nullable: false, initial: 4, cleared: undefined },
    { type: "dateTime", nullable: true, initial: "2026-08-17T10:30:00.000Z", cleared: null },
    { type: "dateTime", nullable: false, initial: "2026-08-17T10:30:00.000Z", cleared: undefined },
    { type: "select", nullable: true, initial: "draft", cleared: null },
    { type: "select", nullable: false, initial: "draft", cleared: undefined },
  ] as const)(
    "writes $cleared for a cleared $type field (nullable: $nullable)",
    async ({ type, nullable, initial, cleared }) => {
      render(<ClearingForm type={type} nullable={nullable} initial={initial} />);

      await clearControl(type);

      expect(getInput(clearForms.current as FormStore, { path: ["value"] })).toBe(cleared);
    },
  );
});
