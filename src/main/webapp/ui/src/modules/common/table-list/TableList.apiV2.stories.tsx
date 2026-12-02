import type { Meta, StoryObj } from "@storybook/tanstack-react";
import { NuqsAdapter } from "nuqs/adapters/react";
import { v2ListEnvelope } from "@/__tests__/helpers/v2ListEnvelope";
import { apiV2SerializeQuery } from "@/modules/common/api/v2/apiV2SerializeQuery";
import type { CollectionRow } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import type { ApiV2CollectionMetadata } from "./api-v2/metadata";
import { usePersistedApiV2TableList } from "./hooks/useApiV2TableList";
import { tableViewDescriptor } from "./persistence";
import { TableList } from "./TableList";
import {
  researchRecordSchema as documentSchema,
  type ResearchRecord,
  storyConfig,
  storyRecords,
} from "./TableList.stories";

// Production modules read this object from the generated API V2 OpenAPI metadata.
const metadata: ApiV2CollectionMetadata<ResearchRecord> = {
  resourceName: "records",
  fields: ["id", "title", "owner", "score", "enabled", "modifiedAt"],
  sorting: {
    fields: ["title", "owner", "score", "enabled", "modifiedAt"],
    default: [{ field: "modifiedAt", direction: "desc" }],
    maximumFields: 5,
  },
  filtering: {
    selectors: {
      title: { operators: ["==", "!=", "=contains=", "=like="], wildcards: true },
      owner: { operators: ["==", "!=", "=contains="], wildcards: true },
      score: { operators: ["==", "!=", "=gt=", "=ge=", "=lt=", "=le="], wildcards: false },
      enabled: { operators: ["==", "!=", "=exists="], wildcards: false },
      modifiedAt: { operators: ["==", "=gt=", "=ge=", "=lt=", "=le="], wildcards: false },
    },
    limits: {
      maximumComparisons: 50,
      maximumLikeComparisons: 10,
      maximumNesting: 10,
      maximumArguments: 100,
      maximumWhereLength: 4096,
    },
  },
  pagination: { defaultLimit: 5, maximumLimit: 100 },
};

const resource = {
  name: "records",
  list: {
    queryKey: (params?: Record<string, unknown>) => ["/api/v2/records", params] as const,
    request: async (params: { page?: number; limit?: number; totals?: boolean } = {}) => {
      const page = params.page ?? 1;
      const limit = params.limit ?? 5;
      return {
        ...v2ListEnvelope(storyRecords.slice((page - 1) * limit, page * limit), {
          page,
          limit,
          totals: params.totals ? storyRecords.length : false,
        }),
        hasNextPage: page * limit < storyRecords.length,
      };
    },
  },
};

const apiV2Table = tableViewDescriptor(storyConfig, "issue", { parameterPrefix: "api-v2-records" });

function ApiV2Demo() {
  const table = usePersistedApiV2TableList({
    persistence: apiV2Table,
    resource,
    config: storyConfig,
    documentSchema,
    metadata,
    query: { keepPreviousData: true },
  });
  const request = `/api/v2/records?${apiV2SerializeQuery(table.adapter.toRequestParams(table.state))}`;

  return (
    <div className="mx-auto max-w-7xl p-8">
      <TableList {...table.tableProps} />
      <output className="mt-4 block overflow-x-auto rounded-sm bg-muted p-3 text-xs">{request}</output>
    </div>
  );
}

// A fixed projection always selects `owner`, so the title renderer may read it whichever columns are visible.
const fixedProjectionConfig = resolveCollectionConfig<
  ResearchRecord,
  "id",
  "title",
  CollectionRow<ResearchRecord, "id" | "title" | "owner">
>({
  ...storyConfig,
  fields: storyConfig.fields.map((field) =>
    field.name === "title" ? { ...field, list: { renderCell: ({ row }) => `${row.title} (${row.owner})` } } : field,
  ),
});

function FixedProjectionDemo() {
  const table = usePersistedApiV2TableList({
    persistence: apiV2Table,
    resource,
    config: fixedProjectionConfig,
    documentSchema,
    metadata,
    request: { projection: { fixed: ["owner"] } },
    query: { keepPreviousData: true },
  });

  return (
    <div className="mx-auto max-w-7xl p-8">
      <TableList {...table.tableProps} />
    </div>
  );
}

const meta = {
  title: "Components/Table List/API v2",
  component: ApiV2Demo,
  tags: ["autodocs"],
  parameters: { layout: "fullscreen" },
  decorators: [
    (Story) => (
      <NuqsAdapter>
        <I18nRoot namespaces={["common"]}>
          <Story />
        </I18nRoot>
      </NuqsAdapter>
    ),
  ],
} satisfies Meta<typeof ApiV2Demo>;

export default meta;
type Story = StoryObj<typeof meta>;

export const StandardFetcher: Story = {};

export const FixedProjection: Story = { render: () => <FixedProjectionDemo /> };
