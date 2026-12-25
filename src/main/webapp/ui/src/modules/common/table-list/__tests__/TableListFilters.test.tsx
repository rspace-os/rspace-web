import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { queryKeys } from "@/modules/common/hooks/auth";
import type { RuntimeFieldDefinition } from "../api-v2/runtimeFieldCatalog";
import { TableListFilters } from "../components/TableListFilters";
import { serializeRsqlExpression } from "../rsql";
import { TableList } from "../TableList";
import type { FilterState } from "../types";
import { chooseFilterField, chooseFilterOperator, chooseFilterValue } from "./tableListTestHelpers";

type TestRecord = { id: string; title: string; owner: string; modifiedAt: string };
const config = resolveCollectionConfig<TestRecord>({
  slug: "records",
  idField: "id",
  labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
  useAsTitle: "title",
  defaultColumns: ["title", "owner", "modifiedAt"],
  listSearchableFields: ["title", "owner"],
  defaultSort: [{ field: "modifiedAt", direction: "desc" }],
  fields: [
    { name: "id", labelKey: "tableListExamples:fields.id", type: "text", list: false },
    { name: "title", labelKey: "tableListExamples:fields.title", type: "text" },
    { name: "owner", labelKey: "tableListExamples:fields.owner", type: "text" },
    { name: "modifiedAt", labelKey: "tableListExamples:fields.modified", type: "dateTime" },
  ],
});
const records: readonly TestRecord[] = [];
const emptyFilters: FilterState<TestRecord> = { search: "", expression: null };

type StatusRecord = { id: string; title: string; status: string };

const statusConfig = resolveCollectionConfig<StatusRecord>({
  slug: "statuses",
  idField: "id",
  labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
  useAsTitle: "title",
  defaultColumns: ["title", "status"],
  fields: [
    { name: "id", labelKey: "tableListExamples:fields.id", type: "text", list: false },
    { name: "title", labelKey: "tableListExamples:fields.title", type: "text" },
    {
      name: "status",
      labelKey: "tableListExamples:fields.status",
      type: "select",
      options: ["Draft", "Published"],
    },
  ],
});

const statusRecords: readonly StatusRecord[] = [];

describe("TableList filters", () => {
  it("groups related fields and their custom-field picker and defaults new selections to equals", async () => {
    const user = userEvent.setup();
    const relatedConfig = {
      ...config,
      fields: config.fields.map((field) =>
        field.name === "owner"
          ? {
              ...field,
              label: "Bookable item → Name",
              origin: {
                kind: "relationshipTarget" as const,
                via: { name: "target", label: { text: "Bookable item" } },
                groupLabelKey: "tableList.fieldGroups.relationshipFields" as const,
              },
            }
          : field,
      ),
      runtimeSources: [
        {
          namespace: "target.extraFields",
          via: { name: "target", label: { text: "Bookable item" } },
          catalog: "/api/v2/instruments/fields/extraFields",
          maximumLimit: 200,
          filterable: true,
          columnSelectable: false,
        },
      ],
    };
    const onApply = vi.fn();
    render(
      <TableListFilters
        controlPanelId="table-list-control-panel"
        config={relatedConfig}
        expression={{ kind: "comparison", field: "owner", operator: "contains", value: "Microscope" }}
        onApply={onApply}
        runtimeFields={{ definitions: [], onSelect: vi.fn() }}
        onClose={() => undefined}
      />,
    );
    expect(screen.getByRole("combobox", { name: "common:tableList.filters.operator" })).toHaveValue(
      "common:tableList.filters.operators.contains",
    );
    await user.click(screen.getByRole("combobox", { name: "common:tableList.filters.field" }));
    const group = screen.getByRole("group", { name: "Bookable item" });
    expect(within(group).getByRole("option", { name: "Bookable item → Name" })).toBeVisible();
    expect(within(group).getByRole("option", { name: "common:tableList.filters.customField.option" })).toBeVisible();
    await user.click(within(group).getByRole("option", { name: "Bookable item → Name" }));
    expect(screen.getByRole("combobox", { name: "common:tableList.filters.operator" })).toHaveValue(
      "common:tableList.filters.operators.equals",
    );
    await chooseFilterField(user, "tableListExamples:fields.title");
    expect(screen.getByRole("combobox", { name: "common:tableList.filters.operator" })).toHaveValue(
      "common:tableList.filters.operators.contains",
    );
  });

  it("returns the complete loaded definition when reusing a runtime field", async () => {
    const user = userEvent.setup();
    const selectRuntimeField = vi.fn();
    const definition: RuntimeFieldDefinition = {
      id: "SF104",
      selector: "customFields.SF104",
      label: "Hazard class",
      type: "radio",
      jsonType: "string",
      operators: ["==", "!=", "=in=", "=out=", "=exists="],
      supportsWildcards: true,
      columnSelectable: true,
      sortable: false,
      source: { id: "IT9", label: "Cell line template" },
      options: ["BSL-1", "BSL-2"],
    };
    const runtimeConfig = {
      ...config,
      runtimeNamespaces: ["customFields", "extraFields"],
      runtimeSources: [
        {
          namespace: "customFields",
          catalog: "/api/v2/instruments/fields/customFields",
          maximumLimit: 200,
          filterable: true,
          columnSelectable: true,
        },
        {
          namespace: "extraFields",
          catalog: "/api/v2/instruments/fields/extraFields",
          maximumLimit: 200,
          filterable: true,
          columnSelectable: true,
        },
      ],
      fields: [
        ...config.fields,
        {
          ...config.fields[1],
          name: "customFields.SF104",
          labelKey: definition.selector,
          label: definition.label,
          form: false,
          capabilities: {
            sortable: false,
            filterOperators: ["equals", "notEquals", "in", "notIn", "exists"],
            supportsWildcards: true,
          },
          origin: {
            kind: "runtimeField",
            groupLabelKey: "tableList.fieldGroups.customFields",
            sourceLabel: definition.source.label,
            namespace: "customFields",
          },
        },
      ],
    } as unknown as typeof config;
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    queryClient.setQueryData(queryKeys.oauthToken(), "test-token");
    render(
      <QueryClientProvider client={queryClient}>
        <TableList
          config={runtimeConfig}
          rows={records}
          getRowId={(row) => row.id}
          runtimeFields={{
            definitions: [
              { namespace: "customFields", definitions: [definition] },
              { namespace: "extraFields", definitions: [] },
            ],
            onSelect: selectRuntimeField,
          }}
          features={{
            filtering: { value: emptyFilters, onChange: vi.fn() },
            sorting: false,
            pagination: false,
            columns: false,
          }}
        />
      </QueryClientProvider>,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await chooseFilterField(user, "common:tableList.filters.customField.option");
    await user.click(screen.getByRole("combobox", { name: "common:tableList.filters.customField.searchLabel" }));
    await user.click(
      await screen.findByRole("option", { name: "Hazard classcommon:tableList.filters.customField.sourceAndId" }),
    );

    expect(selectRuntimeField).toHaveBeenCalledWith("customFields", definition);
  });

  it("does not commit draft changes until Apply filters is selected", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: emptyFilters, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await user.type(screen.getByRole("textbox", { name: "common:tableList.filters.value" }), "Alpha");
    expect(onChange).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));
    expect(onChange).toHaveBeenCalledWith({
      search: "",
      expression: { kind: "comparison", field: "title", operator: "contains", value: "Alpha" },
    });
  });

  it("applies immediately when the filters are cleared", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: {
            value: { search: "", expression: { kind: "comparison", field: "title", operator: "contains", value: "A" } },
            onChange,
          },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.applied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.clearAll" }));

    expect(onChange).toHaveBeenCalledWith({ search: "", expression: null });
  });

  it("discards draft changes when the panel is closed", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: emptyFilters, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await user.type(screen.getByRole("textbox", { name: "common:tableList.filters.value" }), "Alpha");
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.closeFilters" }));
    expect(onChange).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    expect(screen.queryByDisplayValue("Alpha")).not.toBeInTheDocument();
  });

  it("selects multiple values from a field's constant options", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={statusConfig}
        rows={statusRecords}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: { search: "", expression: null }, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await chooseFilterField(user, "tableListExamples:fields.status");
    await chooseFilterOperator(user, "common:tableList.filters.operators.notIn");
    const values = screen.getByRole("combobox", { name: "common:tableList.filters.value" });
    await user.click(values);
    await user.click(await screen.findByRole("option", { name: "Draft" }));
    await user.click(values);
    await user.click(await screen.findByRole("option", { name: "Published" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));

    expect(onChange).toHaveBeenCalledWith({
      search: "",
      expression: { kind: "comparison", field: "status", operator: "notIn", value: ["Draft", "Published"] },
    });
  });

  it("defaults select fields to equals for single-value filtering", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={statusConfig}
        rows={statusRecords}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: { search: "", expression: null }, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await chooseFilterField(user, "tableListExamples:fields.status");
    await chooseFilterValue(user, "Draft");
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));

    expect(onChange).toHaveBeenCalledWith({
      search: "",
      expression: { kind: "comparison", field: "status", operator: "equals", value: "Draft" },
    });
  });

  it("offers only the field's own operators", async () => {
    const user = userEvent.setup();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: emptyFilters, onChange: vi.fn() },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await chooseFilterField(user, "tableListExamples:fields.modified");

    await user.click(screen.getByRole("combobox", { name: "common:tableList.filters.operator" }));
    expect(await screen.findByRole("option", { name: "common:tableList.filters.operators.equals" })).toBeVisible();
    expect(screen.queryByRole("option", { name: "common:tableList.filters.operators.in" })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "common:tableList.filters.operators.notIn" })).not.toBeInTheDocument();
  });

  it("keeps a nested OR group through an edit, and drops only that group when it is removed", async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    const group = {
      kind: "or" as const,
      children: [
        { kind: "comparison" as const, field: "owner" as const, operator: "equals" as const, value: "Ada" },
        { kind: "comparison" as const, field: "owner" as const, operator: "equals" as const, value: "Grace" },
      ],
    };
    const titleRule = {
      kind: "comparison" as const,
      field: "title" as const,
      operator: "contains" as const,
      value: "A",
    };
    render(
      <TableListFilters
        controlPanelId="table-list-control-panel"
        config={config}
        expression={{ kind: "and", children: [titleRule, group] }}
        onApply={onApply}
        onClose={() => undefined}
      />,
    );
    expect(screen.getByText("common:tableList.filters.savedGroup")).toBeVisible();
    expect(screen.getByText(serializeRsqlExpression(group))).toBeVisible();

    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await user.type(screen.getAllByRole("textbox", { name: "common:tableList.filters.value" })[1], "B");
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));
    expect(onApply).toHaveBeenLastCalledWith({
      kind: "and",
      children: [titleRule, { ...titleRule, value: "B" }, group],
    });

    const removeButtons = screen.getAllByRole("button", { name: "common:tableList.actions.removeFilter" });
    await user.click(removeButtons[0]);
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));
    expect(onApply).toHaveBeenLastCalledWith(
      expect.objectContaining({ kind: "and", children: [titleRule, { ...titleRule, value: "B" }] }),
    );
  });

  it("applies a Missing presence filter as false", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: emptyFilters, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "common:tableList.filters.noneApplied" }));
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.addFilter" }));
    await chooseFilterOperator(user, "common:tableList.filters.operators.exists");
    await chooseFilterValue(user, "common:tableList.filters.missing");
    await user.click(screen.getByRole("button", { name: "common:tableList.actions.applyFilters" }));

    expect(onChange).toHaveBeenCalledWith({
      search: "",
      expression: { kind: "comparison", field: "title", operator: "exists", value: false },
    });
  });
});

describe("TableList filters in English", () => {
  // In cimode a toolbar button's aria-label and its visible text are different keys, so axe's
  // label-content-name-mismatch rule could never pass.
  setupRealAppI18n();

  it("takes user-entered chips without suggesting values for a free-text in filter, accessibly", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const { container } = render(
      <TableList
        config={config}
        rows={records}
        getRowId={(row) => row.id}
        features={{
          filtering: { value: emptyFilters, onChange },
          sorting: false,
          pagination: false,
          columns: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: "Filters, none applied" }));
    await user.click(screen.getByRole("button", { name: "Add filter" }));
    await user.click(screen.getByRole("combobox", { name: "Operator for filter 1" }));
    await user.click(await screen.findByRole("option", { name: "is one of" }));
    const values = screen.getByRole("combobox", { name: "Value for filter 1" });
    await user.click(values);
    expect(screen.queryByRole("option")).not.toBeInTheDocument();
    await user.type(values, "Alpha, Inc.{Enter}");
    await user.type(values, "Beta{Enter}");
    await user.tab();

    const chips = within(screen.getByRole("listitem"));
    expect(chips.getByText("Alpha, Inc.")).toBeVisible();
    expect(chips.getByText("Beta")).toBeVisible();
    await expectAccessible(container);
    await user.click(screen.getByRole("button", { name: "Apply filters" }));
    expect(onChange).toHaveBeenCalledWith({
      search: "",
      expression: { kind: "comparison", field: "title", operator: "in", value: ["Alpha, Inc.", "Beta"] },
    });
  });
});
