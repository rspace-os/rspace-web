import type { Meta, StoryObj } from "@storybook/tanstack-react";
import { ArchiveIcon, CircleCheckIcon, FileTextIcon, ScanSearchIcon } from "lucide-react";
import * as v from "valibot";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import { optionsDependOn } from "./dependencies";
import { RenderFields } from "./RenderFields";
import { FormWithValues } from "./renderFieldsStorySupport.story";
import { useCollectionForm } from "./useCollectionForm";
import "./__tests__/i18n/collectionFormExamples";

type CardSelectDocument = {
  enabled: boolean;
  status: string;
};

function CardOptionLabel({ icon: Icon, label }: { icon: typeof FileTextIcon; label: string }) {
  return (
    <span className="flex items-center gap-3">
      <Icon aria-hidden="true" className="size-5 shrink-0" />
      <span>{label}</span>
    </span>
  );
}

const cardSelectConfig = resolveCollectionConfig<CardSelectDocument>({
  slug: "card-select-example",
  idField: "status",
  labels: {
    singularKey: "collectionFormExamples:record",
    pluralKey: "collectionFormExamples:records",
  },
  useAsTitle: "status",
  defaultColumns: ["status"],
  fields: [
    { name: "enabled", type: "boolean", labelKey: "collectionFormExamples:fields.enabled" },
    {
      name: "status",
      type: "select",
      labelKey: "collectionFormExamples:fields.status",
      form: {
        widget: "card",
        isOptionDisabled: optionsDependOn(["enabled"], (option, data) => {
          const value = typeof option === "string" ? option : option.value;
          return value === "archived" || (value === "published" && data.enabled !== true);
        }),
      },
      options: [
        {
          label: <CardOptionLabel icon={FileTextIcon} label="Draft" />,
          textValue: "Draft",
          value: "draft",
        },
        {
          label: <CardOptionLabel icon={ScanSearchIcon} label="In review" />,
          textValue: "In review",
          value: "review",
        },
        {
          label: <CardOptionLabel icon={CircleCheckIcon} label="Published" />,
          textValue: "Published",
          value: "published",
        },
        {
          label: <CardOptionLabel icon={ArchiveIcon} label="Archived" />,
          textValue: "Archived",
          value: "archived",
        },
      ],
    },
  ],
});

function CardSelectExample() {
  const { form, schema } = useCollectionForm({
    schema: v.object({ enabled: v.boolean(), status: v.string() }),
    initialInput: { enabled: false, status: "draft" },
  });

  return (
    <FormWithValues form={form}>
      <RenderFields fields={cardSelectConfig.fields} form={form} schema={schema} />
    </FormWithValues>
  );
}

const meta = {
  title: "Components/Collection Form/Card Select",
  component: CardSelectExample,
  tags: ["autodocs"],
  decorators: [
    (Story) => (
      <I18nRoot namespaces={["common"]}>
        <Story />
      </I18nRoot>
    ),
  ],
} satisfies Meta<typeof CardSelectExample>;

export default meta;
type Story = StoryObj<typeof meta>;

export const CardSelect: Story = {};
