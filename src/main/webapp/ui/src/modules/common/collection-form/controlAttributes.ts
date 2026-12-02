import type { FocusEventHandler } from "react";
import type { ControlProps } from "./RenderFields.types";

/** What every control takes; Base UI's field wires its id, label, description and validity. */
export function controlAttributes<TDocument>({ disabled, fieldApi, fieldConfig }: ControlProps<TDocument>) {
  // Formisch ignores the event; custom controls may focus a wrapper instead of a native input.
  const onFocus: FocusEventHandler<HTMLElement> = fieldApi.props.onFocus;
  const onBlur: FocusEventHandler<HTMLElement> = fieldApi.props.onBlur;
  return {
    name: fieldConfig.name,
    disabled,
    required: fieldConfig.required,
    autoFocus: fieldApi.props.autoFocus,
    onFocus,
    onBlur,
  };
}
