import { Temporal } from "@js-temporal/polyfill";
import { instantToLocalInput, instantToWire, localInputToInstant, parseInstant } from "@/modules/common/time/instant";
import { Input } from "@/modules/common/ui/input";
import { controlAttributes } from "../controlAttributes";
import { FormField } from "../FormField";
import { emptyNullableValue } from "../fieldValues";
import type { ControlProps, FieldRendererProps } from "../RenderFields.types";

/** A decoded REST API v2 instant or wire text, as the browser-local `datetime-local` value. */
function toInputValue(value: unknown): string {
  if (value instanceof Temporal.Instant) return instantToLocalInput(value, { smallestUnit: "minute" });
  if (typeof value !== "string" || value === "") return "";
  const instant = parseInstant(value);
  return instant === null ? value.slice(0, 16) : instantToLocalInput(instant, { smallestUnit: "minute" });
}

function fromInputValue(value: string, nullable: boolean | undefined): string | null | undefined {
  if (value === "") return emptyNullableValue(nullable);
  const instant = localInputToInstant(value);
  return instant === null ? value : instantToWire(instant);
}

function DateTimeFieldControl<TDocument>(props: ControlProps<TDocument, "dateTime">) {
  const { fieldApi, fieldConfig } = props;
  return (
    <Input
      {...controlAttributes(props)}
      className="rounded-sm"
      type="datetime-local"
      value={toInputValue(fieldApi.input)}
      readOnly={fieldConfig.readOnly}
      ref={fieldApi.props.ref}
      onFocus={fieldApi.props.onFocus}
      onBlur={fieldApi.props.onBlur}
      onChange={(event) => fieldApi.onChange(fromInputValue(event.currentTarget.value, fieldConfig.nullable))}
    />
  );
}

export function DateTimeField<TDocument extends Record<string, unknown>>(
  props: FieldRendererProps<TDocument, "dateTime">,
) {
  return (
    <FormField {...props}>
      {(controlProps) => <DateTimeFieldControl {...controlProps} fieldConfig={props.fieldConfig} />}
    </FormField>
  );
}
