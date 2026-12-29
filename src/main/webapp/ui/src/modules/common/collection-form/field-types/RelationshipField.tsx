import { type FormStore, useField } from "@formisch/react";
import { getFieldStore, INTERNAL } from "@formisch/react/internals";
import type { Namespace } from "i18next";
import { Suspense, useCallback, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import { collectionText } from "@/modules/common/collection/config";
import { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import {
  formatRelationshipValues,
  parseRelationshipValues,
} from "@/modules/common/relationship-picker/relationshipValues";
import { databaseId } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOption, ToOneRelationshipValue } from "@/modules/common/relationship-picker/types";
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
import { controlAttributes } from "../controlAttributes";
import { FormField } from "../FormField";
import { emptyNullableValue } from "../fieldValues";
import type { ControlProps, FieldRendererProps } from "../RenderFields.types";

const relationshipReferenceSchema = v.object({ relationTo: v.string(), value: v.union([v.string(), v.number()]) });

/** The `value` of a relationship write reference, or undefined when the input is empty. */
function referencedValue(input: unknown): string | number | undefined {
  const reference = v.safeParse(relationshipReferenceSchema, input);
  return reference.success ? reference.output.value : undefined;
}

function referencedValues(input: unknown): readonly (string | number)[] {
  return (Array.isArray(input) ? input : []).map(referencedValue).filter((value) => value !== undefined);
}

/** The picker's value: one global ID, or a comma-separated list for a to-many field. */
function pickerValue(input: unknown, globalIdPrefix: string | undefined, hasMany: boolean): string {
  if (!globalIdPrefix) return "";
  if (!hasMany) {
    const value = referencedValue(input);
    return value === undefined ? "" : `${globalIdPrefix}${value}`;
  }
  return formatRelationshipValues(referencedValues(input).map((value) => `${globalIdPrefix}${value}`));
}

/**
 * The keys of a to-one input Formisch keeps as an empty reference. A required reference schema that
 * starts empty is stored as `{ relationTo: undefined, value: undefined }`, and validation reports it
 * on those keys rather than on the field.
 */
function emptyReferenceKeys(input: unknown): string[] {
  if (typeof input !== "object" || input === null || Array.isArray(input) || referencedValue(input) !== undefined)
    return [];
  return Object.keys(input);
}

/**
 * The keys of `name` the form schema declares. An opaque schema such as `v.unknown()` declares none, so the
 * picker keeps its parent binding: `useField` throws for a path the schema has no store for.
 */
function declaredKeys(form: FormStore, name: string): ReadonlySet<string> {
  const store = getFieldStore(form[INTERNAL], [name]);
  return new Set(store?.kind === "object" ? Object.keys(store.children) : []);
}

/** A form whose top-level values are objects, so a path may name a key inside one. */
type ReferenceFormSchema = v.GenericSchema<Record<string, Record<string, unknown>>>;

/** Registers the picker as the element of an inner reference key, so a failed submit focuses it. */
function InnerKeyFocusTarget({
  element,
  form,
  path,
}: {
  element: HTMLInputElement | null;
  form: FormStore;
  path: [string, string];
}) {
  // Only rendered for a key the schema declares, so the path has a field store.
  const { props } = useField(form as FormStore<ReferenceFormSchema>, { path });
  useEffect(() => {
    if (element) props.ref(element);
  }, [element, props]);
  return null;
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

function RelationshipFieldControl<TDocument extends Record<string, unknown>>(
  props: ControlProps<TDocument, "relationship"> & { onElement: (element: HTMLInputElement | null) => void },
) {
  const {
    disabled,
    fieldApi,
    fieldConfig,
    label,
    onElement,
    relationshipOptionAvailability,
    relationshipOptions,
    relationshipSources,
  } = props;
  const { t } = useTranslation<Namespace>("common");
  const anchor = useComboboxAnchor();
  const options = relationshipOptions[fieldConfig.relationTo] ?? [];
  const formConfig = fieldConfig.form || undefined;
  const isDisabled = disabled || fieldConfig.readOnly;
  const attributes = controlAttributes(props);
  // A search combobox shows the selected label in its input, so clearing is how a user starts a new search.
  const showClear = !isDisabled;
  const reference = (value: string | number): ToOneRelationshipValue => ({ relationTo: fieldConfig.relationTo, value });
  const fieldRef = fieldApi.props.ref;
  const inputRef = useCallback(
    (element: HTMLInputElement | null) => {
      fieldRef(element);
      onElement(element);
    },
    [fieldRef, onElement],
  );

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
                  .filter((id) => id !== null)
                  .map(reference),
              );
              return;
            }

            const id = databaseId(source, globalId);
            fieldApi.onChange(id === null ? emptyNullableValue(fieldConfig.nullable) : reference(id));
          }}
          onOptionChange={formConfig?.onOptionChange}
          {...attributes}
          disabled={isDisabled}
          ariaLabel={label}
          inputRef={inputRef}
          showClear={showClear}
          browseEmptyMessage={
            formConfig?.browseEmptyMessageKey ? collectionText(t)(formConfig.browseEmptyMessageKey) : undefined
          }
        />
      </Suspense>
    );
  }

  if (!fieldConfig.hasMany) {
    const value = referencedValue(fieldApi.input);
    const selected = options.find((option) => option.value === value) ?? null;
    return (
      <Combobox
        items={options}
        value={selected}
        disabled={isDisabled}
        isItemEqualToValue={(option, value) => option.value === value.value}
        itemToStringLabel={(option) => option.label}
        onValueChange={(option) => {
          fieldApi.onChange(option ? reference(option.value) : emptyNullableValue(fieldConfig.nullable));
          formConfig?.onOptionChange?.(option);
        }}
      >
        <ComboboxInput
          {...attributes}
          disabled={isDisabled}
          clearLabel={t("collectionForm.actions.clear", { field: label })}
          placeholder={t("collectionForm.relationship.search", { field: label })}
          showClear={showClear}
          triggerLabel={t("collectionForm.actions.openOptions", { field: label })}
          ref={inputRef}
        />
        <RelationshipOptionsContent label={label} emptyMessage={t("collectionForm.relationship.empty")} />
      </Combobox>
    );
  }

  const selected = referencedValues(fieldApi.input).map(
    (value) => options.find((option) => option.value === value) ?? { value, label: String(value) },
  );
  return (
    <Combobox
      items={options}
      value={selected}
      multiple
      disabled={isDisabled}
      isItemEqualToValue={(option, value) => option.value === value.value}
      itemToStringLabel={(option) => option.label}
      onValueChange={(nextOptions) => fieldApi.onChange(nextOptions.map((option) => reference(option.value)))}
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
          {...attributes}
          disabled={isDisabled}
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
  const [element, setElement] = useState<HTMLInputElement | null>(null);
  return (
    <FormField {...props} deepErrors>
      {(controlProps) => (
        <>
          {props.fieldConfig.hasMany
            ? null
            : emptyReferenceKeys(controlProps.fieldApi.input)
                .filter((key) => declaredKeys(props.form, props.fieldConfig.name).has(key))
                .map((key) => (
                  <InnerKeyFocusTarget
                    key={key}
                    element={element}
                    form={props.form}
                    path={[props.fieldConfig.name, key]}
                  />
                ))}
          <RelationshipFieldControl {...controlProps} fieldConfig={props.fieldConfig} onElement={setElement} />
        </>
      )}
    </FormField>
  );
}
