import { type FormStore, getDeepErrors, useField } from "@formisch/react";
import type { Namespace } from "i18next";
import { type ReactNode, useId } from "react";
import { useTranslation } from "react-i18next";
import {
  collectionText,
  type FieldConditionContext,
  type ResolvedFieldConfig,
} from "@/modules/common/collection/config";
import { useFieldLabels } from "@/modules/common/collection/useFieldLabels";
import type { RelationshipOptions } from "@/modules/common/relationship-picker/types";
import { FieldContent } from "@/modules/common/ui/field";
import { FieldHelpTooltip } from "@/modules/common/ui/field-help-tooltip";
import { FieldValues } from "./FieldValues";
import { baseUiFrame, structuredFrame } from "./FormFieldFrame";
import { inlineFieldRowClassName } from "./InlineFieldGroup";
import type { ControlProps, FieldLayout } from "./RenderFields.types";

export function FormField<
  TDocument extends Record<string, unknown>,
  TType extends ResolvedFieldConfig<TDocument>["type"] = ResolvedFieldConfig<TDocument>["type"],
>({
  children,
  deepErrors = false,
  disabled,
  explicitControlWiring = false,
  fieldConfig,
  form,
  layout = "stacked",
  orientation = "vertical",
  relationshipOptionAvailability,
  relationshipOptions,
  relationshipSources,
}: {
  children: (props: ControlProps<TDocument, TType>) => ReactNode;
  /** Also shows the errors reported below the field's path, for a value whose inner keys the schema validates. */
  deepErrors?: boolean;
  disabled: boolean;
  /** For a control Base UI's field does not wire: the label targets `id`, and the control wires itself. */
  explicitControlWiring?: boolean;
  fieldConfig: Extract<ResolvedFieldConfig<TDocument>, { type: TType }>;
  form: FormStore;
  layout?: FieldLayout;
  orientation?: "horizontal" | "vertical";
  relationshipOptionAvailability: ControlProps<TDocument, TType>["relationshipOptionAvailability"];
  relationshipOptions: RelationshipOptions;
  relationshipSources: ControlProps<TDocument, TType>["relationshipSources"];
}) {
  const { t } = useTranslation<Namespace>("common");
  const keyText = collectionText(t);
  const { fieldLabel } = useFieldLabels();
  const id = `${useId()}-${fieldConfig.name}`;
  const path: [string] = [fieldConfig.name];
  const fieldApi = useField(form, { path });
  const formConfig = fieldConfig.form || undefined;

  const description =
    formConfig?.description ?? (formConfig?.descriptionKey ? keyText(formConfig.descriptionKey) : undefined);
  const descriptionId = description ? `${id}-description` : undefined;
  const errors = (deepErrors ? getDeepErrors(form, { path }) : fieldApi.errors) ?? [];
  const invalid = errors.length > 0;
  const errorId = invalid ? `${id}-error` : undefined;
  const describedBy = [descriptionId, errorId].filter(Boolean).join(" ") || undefined;
  const label = fieldLabel(fieldConfig);
  const checkboxHelp =
    fieldConfig.type === "boolean" && description ? (
      <FieldHelpTooltip label={label}>{description}</FieldHelpTooltip>
    ) : null;
  const labelBody = (
    <>
      {label}
      {fieldConfig.required ? <span aria-hidden="true">{"*"}</span> : null}
    </>
  );
  const control = children({
    describedBy,
    disabled,
    fieldApi,
    fieldConfig,
    id,
    invalid,
    label,
    relationshipOptionAvailability,
    relationshipOptions,
    relationshipSources,
  });
  const structured = fieldConfig.type === "array" || fieldConfig.type === "object";
  const Frame = structured ? structuredFrame : baseUiFrame;
  const labelFor = structured || explicitControlWiring ? id : undefined;
  const frameState = { disabled, invalid, readOnly: Boolean(fieldConfig.readOnly) };
  const details = (
    <>
      {description ? (
        <Frame.Description id={descriptionId} className={checkboxHelp ? "sr-only" : undefined}>
          {description}
        </Frame.Description>
      ) : null}
      <Frame.Error id={errorId} errors={errors} />
    </>
  );

  // Inline wins over `orientation`: a two-column grid has one place for the
  // label and one for the control, whichever order the field type prefers.
  const renderFrame = () => {
    if (layout === "inline")
      return (
        <Frame.Root {...frameState} className={inlineFieldRowClassName}>
          {/* Only once the row is two columns: the label cell would otherwise stretch to the row and
              drop its text to the top, above a control centred in its own 36 px line. self-start keeps
              the label box to that same 36 px at the top of the row, so a tall control (a textarea)
              aligns the label with its first line rather than its middle. Stacked, the label sits
              directly above its control and needs no line box of its own. */}
          <div className="flex min-w-0 items-center gap-1 @md/inline-fields:self-start">
            <Frame.Label
              htmlFor={labelFor}
              className="@md/inline-fields:min-h-9 @md/inline-fields:items-center @md/inline-fields:self-start"
            >
              {labelBody}
            </Frame.Label>
            {checkboxHelp}
          </div>
          {/* min-h-9 matches an input's height, so a short control (a switch) keeps
              the row the same height as the read-out row it replaces. */}
          <FieldContent className="min-h-9 justify-center">
            {control}
            {details}
          </FieldContent>
        </Frame.Root>
      );
    if (orientation === "horizontal")
      return (
        <Frame.Root {...frameState} orientation="horizontal">
          {control}
          <FieldContent>
            <div className="flex min-w-0 items-center gap-1">
              <Frame.Label htmlFor={labelFor}>{label}</Frame.Label>
              {checkboxHelp}
            </div>
            {details}
          </FieldContent>
        </Frame.Root>
      );
    return (
      <Frame.Root {...frameState}>
        <Frame.Label htmlFor={labelFor}>{labelBody}</Frame.Label>
        {control}
        {details}
      </Frame.Root>
    );
  };
  const frame = renderFrame();

  const condition = formConfig?.condition;
  if (!condition) return frame;
  // The own value is read here, in this component's subscription, never inside FieldValues.
  const value = fieldApi.input as FieldConditionContext<TDocument>["value"];
  return (
    <FieldValues form={form} keys={condition.keys}>
      {(data) => (condition.when({ data: data as Partial<TDocument>, value }) ? frame : null)}
    </FieldValues>
  );
}
