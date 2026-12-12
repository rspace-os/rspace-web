import { Form, useForm } from "@formisch/react";
import type { Meta, StoryObj } from "@storybook/tanstack-react";
import { MapPinIcon } from "lucide-react";
import { expect, userEvent, within } from "storybook/test";
import * as v from "valibot";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { RenderFields } from "@/modules/common/collection-form/RenderFields";
import I18nRoot from "@/modules/common/i18n/I18nRoot";
import type { RelationshipOptions, ToOneRelationshipValue } from "@/modules/common/relationship-picker/types";
import { InventoryItem } from "@/modules/common/ui/inventory-item";
import { instrumentRelationshipSources } from "./instrumentRelationshipSource";
import "@/modules/common/collection-form/__tests__/i18n/collectionFormExamples";

type InventoryRelationshipDocument = {
  inventoryItemId: ToOneRelationshipValue<string> | null;
};

const inventoryRelationshipConfig = resolveCollectionConfig<InventoryRelationshipDocument>({
  slug: "inventory-links",
  idField: "inventoryItemId",
  labels: {
    singularKey: "collectionFormExamples:inventoryItem",
    pluralKey: "collectionFormExamples:inventoryItem",
  },
  useAsTitle: "inventoryItemId",
  defaultColumns: ["inventoryItemId"],
  fields: [
    {
      name: "inventoryItemId",
      type: "relationship",
      labelKey: "collectionFormExamples:inventoryItem",
      relationTo: "inventoryItems",
      hasMany: false,
      nullable: true,
    },
  ],
});

function InventoryRelationshipOption({
  globalId,
  location,
  name,
}: {
  globalId: string;
  location: string;
  name: string;
}) {
  return (
    <>
      <span className="sr-only">{name}</span>
      <div className="pointer-events-none w-full" aria-hidden="true" inert>
        <InventoryItem
          name={name}
          globalId={globalId}
          href={`/inventory/${globalId}`}
          idLinkLabel={`Open inventory record ${globalId}`}
          size="xs"
        >
          <MapPinIcon aria-hidden="true" className="size-3.5 shrink-0" />
          {location}
        </InventoryItem>
      </div>
    </>
  );
}

const inventoryRelationshipOptions: RelationshipOptions = {
  inventoryItems: [
    {
      content: (
        <InventoryRelationshipOption globalId="IC-LSM900" location="Imaging suite 1.02" name="Zeiss LSM 900 confocal" />
      ),
      label: "Zeiss LSM 900 confocal",
      value: "IC-LSM900",
    },
    {
      content: (
        <InventoryRelationshipOption
          globalId="IC-COLD4"
          location="Biobank freezer F-2"
          name="Biobank ultra-low freezer"
        />
      ),
      label: "Biobank ultra-low freezer",
      value: "IC-COLD4",
    },
  ],
};

function InstrumentRelationshipExample() {
  const form = useForm({
    schema: v.object({
      inventoryItemId: v.nullable(
        v.object({
          relationTo: v.string(),
          value: v.string(),
        }),
      ),
    }),
    initialInput: { inventoryItemId: null } satisfies InventoryRelationshipDocument,
  });

  return (
    <Form of={form} className="mx-auto max-w-2xl p-8" onSubmit={() => undefined}>
      <RenderFields
        fields={inventoryRelationshipConfig.fields}
        form={form}
        relationshipOptions={inventoryRelationshipOptions}
        relationshipSources={instrumentRelationshipSources}
      />
    </Form>
  );
}

const meta = {
  title: "Inventory/Instrument Relationship Field",
  component: InstrumentRelationshipExample,
  tags: ["autodocs"],
  decorators: [
    (Story) => (
      <I18nRoot namespaces={["common"]}>
        <Story />
      </I18nRoot>
    ),
  ],
} satisfies Meta<typeof InstrumentRelationshipExample>;

export default meta;
type Story = StoryObj<typeof meta>;

export const InventoryItemRelationship: Story = {
  play: async ({ canvasElement }) => {
    await userEvent.click(within(canvasElement).getByRole("combobox", { name: "Inventory item" }));
    const option = within(canvasElement.ownerDocument.body).getByRole("option", {
      name: "Zeiss LSM 900 confocal",
    });
    const item = option.querySelector<HTMLElement>('[data-slot="item"]');
    if (!item) throw new Error("Expected the inventory option to render an Item");
    await expect(getComputedStyle(item).padding).toBe("0px");
    await userEvent.keyboard("{Escape}");
  },
};
