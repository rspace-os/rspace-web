import { Suspense } from "react";
import { useTranslation } from "react-i18next";
import { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import {
  formatRelationshipValues,
  parseRelationshipValues,
} from "@/modules/common/relationship-picker/relationshipValues";
import { databaseId } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOption } from "@/modules/common/relationship-picker/types";
import {
  Combobox,
  ComboboxChip,
  ComboboxChips,
  ComboboxChipsInput,
  ComboboxContent,
  ComboboxEmpty,
  ComboboxInput,
  ComboboxItem,
  ComboboxList,
  ComboboxValue,
  useComboboxAnchor,
} from "@/modules/common/ui/combobox";
import { Skeleton } from "@/modules/common/ui/skeleton";
import { FormField } from "../FormField";
import { emptyNullableValue } from "../fieldValues";
import type { ControlProps, FieldRendererProps } from "../RenderFields.types";
import { relationshipIdentifiers } from "./relationshipIdentifiers";

function relationshipGlobalId(value: unknown, prefix: string): string {
  const identifiers = relationshipIdentifiers(value);
  const globalId = identifiers.find(
    (identifier): identifier is string =>
      typeof identifier === "string" && identifier.toUpperCase().startsWith(prefix.toUpperCase()),
  );
  if (globalId) return globalId;

  const id = identifiers.find(
    (identifier) => typeof identifier === "number" || (typeof identifier === "string" && /^\d+$/.test(identifier)),
  );
  return id === undefined ? "" : `${prefix}${id}`;
}

/** The picker's value: one global ID, or a comma-separated list for a to-many field. */
function pickerValue(input: unknown, globalIdPrefix: string | undefined, hasMany: boolean): string {
  if (!globalIdPrefix) return "";
  if (!hasMany) return relationshipGlobalId(input, globalIdPrefix);
  return formatRelationshipValues(
    (Array.isArray(input) ? input : [])
      .map((item: unknown) => relationshipGlobalId(item, globalIdPrefix))
      .filter((globalId) => globalId !== ""),
  );
}

function RelationshipOptionsContent({
  anchor,
  emptyMessage,
  label,
}: {
  anchor?: ReturnType<typeof useComboboxAnchor>;
  emptyMessage: string;
  label: string;
}) {
  return (
    <ComboboxContent anchor={anchor}>
      <ComboboxList aria-label={label}>
        {(option: RelationshipOption) => (
          <ComboboxItem key={option.value} value={option}>
            {option.content ?? option.label}
          </ComboboxItem>
        )}
      </ComboboxList>
      <ComboboxEmpty>{emptyMessage}</ComboboxEmpty>
    </ComboboxContent>
  );
}

function RelationshipFieldControl<TDocument extends Record<string, unknown>>({
  disabled,
  fieldApi,
  fieldConfig,
  label,
  relationshipOptionAvailability,
  relationshipOptions,
  relationshipSources,
}: ControlProps<TDocument, "relationship">) {
  const { t } = useTranslation("common");
  const anchor = useComboboxAnchor();
  const options = relationshipOptions[fieldConfig.relationTo] ?? [];
  const isDisabled = disabled || fieldConfig.readOnly;
  const common = {
    name: fieldConfig.name,
    disabled: isDisabled,
    required: fieldConfig.required,
    onFocus: fieldApi.props.onFocus,
    onBlur: fieldApi.props.onBlur,
  };

  const source = relationshipSources[fieldConfig.relationTo];
  if (source) {
    const value = pickerValue(fieldApi.input, source.globalIdPrefix, fieldConfig.hasMany);

    return (
      <Suspense fallback={<Skeleton className="h-9 w-full rounded-sm" />}>
        <RelationshipPicker
          sources={[source]}
          availabilitySource={relationshipOptionAvailability[fieldConfig.relationTo]}
          value={value}
          multiple={fieldConfig.hasMany}
          onChange={(globalId) => {
            if (fieldConfig.hasMany) {
              fieldApi.onChange(
                parseRelationshipValues(globalId, [source])
                  .map((selectedGlobalId) => databaseId(source, selectedGlobalId))
                  .filter((id) => id !== null),
              );
              return;
            }

            const id = databaseId(source, globalId);
            fieldApi.onChange(
              id === null
                ? emptyNullableValue(fieldConfig.nullable)
                : { relationTo: fieldConfig.relationTo, value: id },
            );
          }}
          {...common}
          autoFocus={fieldApi.props.autoFocus}
          ariaLabel={label}
          inputRef={fieldApi.props.ref}
          showClear={!fieldConfig.required}
        />
      </Suspense>
    );
  }

  if (!fieldConfig.hasMany) {
    const identifiers = relationshipIdentifiers(fieldApi.input);
    const selected = options.find((option) => identifiers.includes(option.value)) ?? null;
    return (
      <Combobox
        items={options}
        value={selected}
        disabled={isDisabled}
        isItemEqualToValue={(option, value) => option.value === value.value}
        itemToStringLabel={(option) => option.label}
        onValueChange={(option) =>
          fieldApi.onChange(
            option
              ? { relationTo: fieldConfig.relationTo, value: option.value }
              : emptyNullableValue(fieldConfig.nullable),
          )
        }
      >
        <ComboboxInput
          {...common}
          clearLabel={t("collectionForm.actions.clear", { field: label })}
          placeholder={t("collectionForm.relationship.search", { field: label })}
          showClear={!fieldConfig.required}
          triggerLabel={t("collectionForm.actions.openOptions", { field: label })}
          ref={fieldApi.props.ref}
        />
        <RelationshipOptionsContent label={label} emptyMessage={t("collectionForm.relationship.empty")} />
      </Combobox>
    );
  }

  const values: readonly unknown[] = Array.isArray(fieldApi.input) ? fieldApi.input : [];
  const selected = options.filter((option) => values.includes(option.value));
  return (
    <Combobox
      items={options}
      value={selected}
      multiple
      disabled={isDisabled}
      isItemEqualToValue={(option, value) => option.value === value.value}
      itemToStringLabel={(option) => option.label}
      onValueChange={(nextOptions) => fieldApi.onChange(nextOptions.map((option) => option.value))}
    >
      <ComboboxChips ref={anchor}>
        <ComboboxValue>
          {(nextOptions: RelationshipOption[]) =>
            nextOptions.map((option) => (
              <ComboboxChip
                key={option.value}
                removeLabel={t("collectionForm.relationship.remove", {
                  field: label,
                  item: option.label,
                })}
              >
                {option.label}
              </ComboboxChip>
            ))
          }
        </ComboboxValue>
        <ComboboxChipsInput
          {...common}
          placeholder={t("collectionForm.relationship.search", { field: label })}
          ref={fieldApi.props.ref}
        />
      </ComboboxChips>
      <RelationshipOptionsContent anchor={anchor} label={label} emptyMessage={t("collectionForm.relationship.empty")} />
    </Combobox>
  );
}

export function RelationshipField<TDocument extends Record<string, unknown>>(
  props: FieldRendererProps<TDocument, "relationship">,
) {
  return (
    <FormField {...props}>
      {(controlProps) => <RelationshipFieldControl {...controlProps} fieldConfig={props.fieldConfig} />}
    </FormField>
  );
}
