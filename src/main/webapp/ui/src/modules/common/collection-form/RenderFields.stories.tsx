import { type FormStore, useField } from "@formisch/react";
import type { Meta, StoryObj } from "@storybook/tanstack-react";
import type { Namespace } from "i18next";
import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { expect, userEvent, within } from "storybook/test";
import * as v from "valibot";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { useFieldLabels } from "@/modules/common/collection/useFieldLabels";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import type { RelationshipOptions, ToOneRelationshipValue } from "@/modules/common/relationship-picker/types";
import { Card, CardContent, CardHeader, CardTitle } from "@/modules/common/ui/card";
import { Switch } from "@/modules/common/ui/switch";
import { dependsOn } from "./dependencies";
import { RenderFields } from "./RenderFields";
import type { FormFieldConfig } from "./RenderFields.types";
import { FormWithValues } from "./renderFieldsStorySupport.story";
import { useCollectionForm } from "./useCollectionForm";
import "./__tests__/i18n/collectionFormExamples";

type ExampleDocument = {
  id: string;
  title: string;
  notes: string;
  score: number | null;
  enabled: boolean;
  modifiedAt: string | null;
  status: string | null;
  ownerId: ToOneRelationshipValue<{ id: string; name: string }> | null;
  collaboratorIds: string[];
};

function OptionWithDetail({ detail, label }: { detail: string; label: string }) {
  return (
    <span className="flex flex-col">
      <span>{label}</span>
      <span className="text-xs text-muted-foreground" aria-hidden="true">
        {detail}
      </span>
    </span>
  );
}

const exampleConfig = resolveCollectionConfig<ExampleDocument>({
  slug: "records",
  idField: "id",
  labels: {
    singularKey: "collectionFormExamples:record",
    pluralKey: "collectionFormExamples:records",
  },
  useAsTitle: "title",
  defaultColumns: ["title"],
  fields: [
    { name: "id", type: "text", labelKey: "collectionFormExamples:fields.id", form: false },
    {
      name: "title",
      type: "text",
      labelKey: "collectionFormExamples:fields.title",
      required: true,
      maximumLength: 80,
    },
    {
      name: "notes",
      type: "text",
      labelKey: "collectionFormExamples:fields.notes",
      form: {
        widget: "textarea",
        descriptionKey: "collectionFormExamples:fields.titleDescription",
        condition: dependsOn(["enabled"], ({ data, value }) => data.enabled === true && value !== "hide"),
      },
    },
    {
      name: "score",
      type: "number",
      labelKey: "collectionFormExamples:fields.score",
      nullable: true,
      form: { width: "10rem" },
    },
    { name: "enabled", type: "boolean", labelKey: "collectionFormExamples:fields.enabled" },
    {
      name: "modifiedAt",
      type: "dateTime",
      labelKey: "collectionFormExamples:fields.modified",
      nullable: true,
    },
    {
      name: "status",
      type: "select",
      labelKey: "collectionFormExamples:fields.status",
      nullable: true,
      options: [
        "draft",
        { label: "In review", value: "review" },
        {
          content: <OptionWithDetail detail="Ready to publish" label="Published" />,
          label: "Published",
          value: "published",
        },
      ],
    },
    {
      name: "ownerId",
      type: "relationship",
      labelKey: "collectionFormExamples:fields.owner",
      relationTo: "users",
      hasMany: false,
    },
    {
      name: "collaboratorIds",
      type: "relationship",
      labelKey: "collectionFormExamples:fields.collaborators",
      relationTo: "users",
      hasMany: true,
    },
  ],
});

const exampleFormFields: readonly FormFieldConfig<ExampleDocument>[] = [
  {
    type: "section",
    labelKey: "collectionFormExamples:recordDetails",
    fields: [
      {
        type: "row",
        fields: exampleConfig.fields.filter(
          (field) => field.name === "title" || field.name === "score" || field.name === "modifiedAt",
        ),
      },
      ...exampleConfig.fields.filter(
        (field) =>
          field.type !== "relationship" &&
          field.name !== "title" &&
          field.name !== "score" &&
          field.name !== "modifiedAt",
      ),
    ],
  },
  {
    type: "section",
    labelKey: "collectionFormExamples:relationships",
    fields: exampleConfig.fields.filter((field) => field.type === "relationship"),
  },
];

function exampleFields(...names: ReadonlyArray<keyof ExampleDocument>) {
  return exampleConfig.fields.filter((field) => names.includes(field.name));
}

const compactFormFields: readonly FormFieldConfig<ExampleDocument>[] = [
  { type: "row", fields: exampleFields("title", "score", "status") },
  { type: "row", fields: exampleFields("enabled", "modifiedAt", "ownerId") },
  ...exampleFields("notes", "collaboratorIds"),
];

const primaryFormFields = exampleFields("title", "notes", "enabled");
const metadataFormFields = exampleFields("score", "modifiedAt", "status");
const relationshipFormFields = exampleFields("ownerId", "collaboratorIds");
const presentationFormFields = exampleFields("title", "score", "status", "enabled", "ownerId", "collaboratorIds");
const itemDetailsFormFields = exampleFields(
  "title",
  "notes",
  "score",
  "status",
  "enabled",
  "ownerId",
  "collaboratorIds",
);

// Mirrors the Repeat panel pattern: a group shown only for one value, and a row that closes up
// when one of its fields is hidden.
const conditionalFormFields: readonly FormFieldConfig<ExampleDocument>[] = [
  ...exampleFields("enabled", "status"),
  {
    type: "row",
    fields: exampleConfig.fields.flatMap((field) =>
      field.name === "title"
        ? [field]
        : field.name === "score" && field.type === "number"
          ? [
              {
                ...field,
                form: {
                  ...(field.form || {}),
                  condition: dependsOn<ExampleDocument, ["status"]>(["status"], ({ data }) => data.status === "review"),
                },
              },
            ]
          : [],
    ),
  },
  {
    type: "section",
    labelKey: "collectionFormExamples:relationships",
    fields: relationshipFormFields,
    condition: dependsOn(["enabled"], ({ data }) => data.enabled === true),
  },
];

const presentationDescriptions: Record<keyof ExampleDocument, string> = {
  id: "The permanent identifier for this record.",
  title: "The name that identifies this record in lists and search results.",
  notes: "Background information that helps other people understand the record.",
  score: "A numeric quality score for the record.",
  enabled: "Controls whether this record is available to other people.",
  modifiedAt: "The date and time of the most recent change.",
  status: "The current stage of the review and publication process.",
  ownerId: "The person who is responsible for this record.",
  collaboratorIds: "The people who can contribute to this record.",
};

const controlOnlyClassName =
  "[&_[data-slot=field-content]]:sr-only [&_[data-slot=field-description]]:sr-only [&_[data-slot=field-label]]:sr-only";

function SettingsBooleanToggle({ disabled, form, label }: { disabled: boolean; form: FormStore; label: string }) {
  const fieldApi = useField(form, { path: ["enabled"] });
  return (
    <Switch
      aria-label={label}
      checked={fieldApi.input === true}
      disabled={disabled}
      inputRef={fieldApi.props.ref}
      name="enabled"
      onCheckedChange={(checked) => fieldApi.onChange(checked)}
    />
  );
}

const relationshipOptions: RelationshipOptions = {
  users: [
    { label: "Ada Lovelace", value: "user-1" },
    {
      content: <OptionWithDetail detail="Rear admiral and computer scientist" label="Grace Hopper" />,
      label: "Grace Hopper",
      value: "user-2",
    },
    { label: "Katherine Johnson", value: "user-3" },
  ],
};

const defaultValues: ExampleDocument = {
  id: "RS-1042",
  title: "Organoid culture optimization",
  notes: "Initial notes",
  score: 92,
  enabled: true,
  modifiedAt: "2026-08-04T10:00:00Z",
  status: "draft",
  ownerId: {
    relationTo: "users",
    value: { id: "user-1", name: "Ada Lovelace" },
    globalId: "USER-1",
  },
  collaboratorIds: ["user-2"],
};

function RenderFieldsExample({
  disabled = false,
  presentation = "sectioned",
  sectionVariant,
}: {
  disabled?: boolean;
  presentation?:
    | "sectioned"
    | "compact"
    | "split"
    | "progressive"
    | "settings"
    | "aligned"
    | "prompt-cards"
    | "item-details"
    | "conditional";
  sectionVariant?: "card" | "transparent";
}) {
  const { t } = useTranslation<Namespace>("common");
  const { fieldLabel } = useFieldLabels();
  const schema = v.object({
    id: v.string(),
    title: v.pipe(v.string(), v.nonEmpty("Title is required.")),
    notes: v.string(),
    score: v.nullable(v.number()),
    enabled: v.boolean(),
    modifiedAt: v.nullable(v.string()),
    status: v.nullable(v.string()),
    ownerId: v.nullable(
      v.object({
        relationTo: v.string(),
        value: v.unknown(),
        globalId: v.optional(v.string()),
      }),
    ),
    collaboratorIds: v.array(v.string()),
  });
  const { form, schema: boundSchema } = useCollectionForm({
    schema,
    initialInput: defaultValues,
    validate: "input",
  });

  const fieldProps = {
    disabled,
    form,
    relationshipOptions,
    schema: boundSchema,
  };

  let fields: ReactNode;
  switch (presentation) {
    case "compact":
      fields = (
        <RenderFields {...fieldProps} className="rounded-sm border bg-card p-6 shadow-sm" fields={compactFormFields} />
      );
      break;
    case "split":
      fields = (
        <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(18rem,1fr)]">
          <RenderFields {...fieldProps} fields={primaryFormFields} />
          <aside className="space-y-6">
            <RenderFields
              {...fieldProps}
              fields={[
                {
                  type: "section",
                  labelKey: "collectionFormExamples:recordDetails",
                  fields: metadataFormFields,
                },
                {
                  type: "section",
                  labelKey: "collectionFormExamples:relationships",
                  fields: relationshipFormFields,
                },
              ]}
            />
          </aside>
        </div>
      );
      break;
    case "progressive":
      fields = (
        <div className="space-y-6">
          <RenderFields {...fieldProps} fields={primaryFormFields} />
          <details className="rounded-sm border bg-card p-4">
            <summary className="cursor-pointer font-medium">{t("collectionFormExamples:recordDetails")}</summary>
            <RenderFields {...fieldProps} className="pt-5" fields={metadataFormFields} />
          </details>
          <details className="rounded-sm border bg-card p-4">
            <summary className="cursor-pointer font-medium">{t("collectionFormExamples:relationships")}</summary>
            <RenderFields {...fieldProps} className="pt-5" fields={relationshipFormFields} />
          </details>
        </div>
      );
      break;
    case "settings":
      fields = (
        <div className="divide-y rounded-sm border bg-card shadow-sm">
          {presentationFormFields.map((field) => (
            <div
              key={field.name}
              className="grid gap-5 px-6 py-5 md:grid-cols-[minmax(0,1fr)_minmax(16rem,0.8fr)] md:items-center"
            >
              <div className="space-y-1">
                <h2 className="text-sm font-medium">{fieldLabel(field)}</h2>
                <p className="max-w-xl text-sm text-muted-foreground">{presentationDescriptions[field.name]}</p>
              </div>
              <div className="flex w-full justify-start md:justify-end">
                {field.name === "enabled" ? (
                  <SettingsBooleanToggle disabled={disabled} form={form} label={fieldLabel(field)} />
                ) : (
                  <RenderFields
                    {...fieldProps}
                    className={`${controlOnlyClassName} w-full md:max-w-sm`}
                    fields={[field]}
                  />
                )}
              </div>
            </div>
          ))}
        </div>
      );
      break;
    case "aligned":
      fields = (
        <div className="rounded-sm border bg-card px-6 shadow-sm">
          {presentationFormFields.map((field) => (
            <div
              key={field.name}
              className="grid gap-2 border-b py-4 last:border-b-0 sm:grid-cols-[10rem_minmax(0,1fr)] sm:gap-6"
            >
              <h2 className="pt-2 text-sm font-medium">{fieldLabel(field)}</h2>
              <div className="space-y-2">
                <RenderFields {...fieldProps} className={controlOnlyClassName} fields={[field]} />
                <p className="text-xs text-muted-foreground">{presentationDescriptions[field.name]}</p>
              </div>
            </div>
          ))}
        </div>
      );
      break;
    // Mirrors the "Booking rules" card on the View Bookable Item page
    // (BookableItemPage.tsx), including its responsive inline form layout.
    case "item-details":
      fields = (
        <Card>
          <CardHeader>
            <CardTitle>{t("collectionFormExamples:recordDetails")}</CardTitle>
          </CardHeader>
          <CardContent>
            <RenderFields {...fieldProps} fields={itemDetailsFormFields} layout="inline" />
          </CardContent>
        </Card>
      );
      break;
    case "conditional":
      fields = <RenderFields {...fieldProps} fields={conditionalFormFields} />;
      break;
    case "prompt-cards":
      fields = (
        <div className="grid gap-4 md:grid-cols-2">
          {presentationFormFields.map((field) => (
            <section key={field.name} className="flex flex-col gap-5 rounded-sm border bg-card p-5 shadow-sm">
              <div className="space-y-1">
                <h2 className="font-medium">{fieldLabel(field)}</h2>
                <p className="text-sm text-muted-foreground">{presentationDescriptions[field.name]}</p>
              </div>
              <RenderFields {...fieldProps} className={`${controlOnlyClassName} mt-auto`} fields={[field]} />
            </section>
          ))}
        </div>
      );
      break;
    default:
      fields = (
        <RenderFields
          {...fieldProps}
          fields={exampleFormFields.map((field) =>
            field.type === "section" ? { ...field, variant: sectionVariant } : field,
          )}
        />
      );
  }

  return <FormWithValues form={form}>{fields}</FormWithValues>;
}

const meta = {
  title: "Components/Collection Form/Render Fields",
  component: RenderFieldsExample,
  tags: ["autodocs"],
  decorators: [
    (Story) => (
      <I18nRoot namespaces={["common"]}>
        <Story />
      </I18nRoot>
    ),
  ],
} satisfies Meta<typeof RenderFieldsExample>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {};

export const TransparentSectionField: Story = {
  args: { sectionVariant: "transparent" },
  play: async ({ canvasElement }) => {
    const section = within(canvasElement).getByRole("group", { name: "Record details" });
    const separator = within(section).getByRole("separator");
    const heading = within(section).getByRole("heading");
    await expect(section).toHaveClass("bg-transparent", "ring-0");
    await expect(separator).toBeVisible();
    await expect(Math.round(separator.getBoundingClientRect().top - heading.getBoundingClientRect().bottom)).toBe(4);
    await expect(Math.round(separator.getBoundingClientRect().left)).toBe(
      Math.round(heading.getBoundingClientRect().left),
    );
    await expect(Math.round(separator.getBoundingClientRect().width)).toBe(
      Math.round(heading.getBoundingClientRect().width),
    );
  },
};

// PROTOTYPE: Field-presentation variants, selected as separate Storybook stories.
export const PrototypeCompactGrid: Story = {
  args: { presentation: "compact" },
};

export const PrototypeSplitPane: Story = {
  args: { presentation: "split" },
};

export const PrototypeProgressiveDisclosure: Story = {
  args: { presentation: "progressive" },
};

export const PrototypeSettingsRows: Story = {
  args: { presentation: "settings" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const heading = canvas.getByRole("heading", { name: "Title" });
    const control = canvas.getByRole("textbox", { name: "Title" });
    const toggle = canvas.getByRole("switch", { name: "Enabled" });
    await expect(heading.getBoundingClientRect().right).toBeLessThan(control.getBoundingClientRect().left);
    await expect(Math.round(toggle.getBoundingClientRect().right)).toBe(
      Math.round(control.getBoundingClientRect().right),
    );
    await userEvent.click(toggle);
    await expect(canvas.getByRole("status", { name: "Form values" })).toHaveTextContent('"enabled":false');
  },
};

export const PrototypeAlignedLabels: Story = {
  args: { presentation: "aligned" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const heading = canvas.getByRole("heading", { name: "Title" });
    const control = canvas.getByRole("textbox", { name: "Title" });
    await expect(heading.getBoundingClientRect().right).toBeLessThan(control.getBoundingClientRect().left);
  },
};

export const PrototypePromptCards: Story = {
  args: { presentation: "prompt-cards" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const description = canvas.getByText("The name that identifies this record in lists and search results.");
    const control = canvas.getByRole("textbox", { name: "Title" });
    await expect(description.getBoundingClientRect().bottom).toBeLessThan(control.getBoundingClientRect().top);
  },
};

// Mirrors the "Booking rules" details card on the View Bookable Item page.
export const PrototypeItemDetails: Story = {
  args: { presentation: "item-details" },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement);
    const label = await canvas.findByText("Title", { selector: "label" });
    const control = await canvas.findByRole("textbox", { name: "Title" });
    await expect(label.getBoundingClientRect().right).toBeLessThan(control.getBoundingClientRect().left);
    // One shared label column and one shared control column, across field types.
    const toggleLabel = await canvas.findByText("Enabled", { selector: "label" });
    const toggle = await canvas.findByRole("checkbox", { name: "Enabled" });
    await expect(Math.round(toggleLabel.getBoundingClientRect().left)).toBe(
      Math.round(label.getBoundingClientRect().left),
    );
    await expect(Math.round(toggle.getBoundingClientRect().left)).toBe(
      Math.round(control.getBoundingClientRect().left),
    );
  },
};

export const ConditionalGroups: Story = {
  args: { presentation: "conditional" },
};

export const Disabled: Story = {
  args: { disabled: true },
};
