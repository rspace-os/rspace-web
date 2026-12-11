import TextField, { type TextFieldProps } from "@mui/material/TextField";
import type React from "react";
import { useTranslation } from "react-i18next";
import NoValue from "../../components/NoValue";
import { INPUT_NUMBER_PATTERN, isInputNumber } from "./numberInputValue";

export type NumberFieldArgs = {
  // required
  value: string | number;

  // optional
  autoFocus?: boolean;
  "data-test-id"?: string;
  disabled?: boolean;
  placeholder?: string;
  error?: boolean;
  fullWidth?: boolean;
  helperText?: React.ReactNode;
  name?: string;
  onChange?: (
    /*
     * The returned value has to be a string because it is perfectly valid
     * for the user to input a string that is not a valid encoding of a
     * number on their way to entering something value, and that should be
     * storable in state variables. Examples include the empty string and
     * strings ending in the letter "e".
     */
    event: React.ChangeEvent<HTMLInputElement>,
  ) => void;
  onFocus?: (event: React.FocusEvent<HTMLInputElement>) => void;
  onBlur?: (event: React.FocusEvent<HTMLInputElement>) => void;
  onKeyDown?: (event: { key: string }) => void;
  size?: "small" | "medium";
  slotProps?: TextFieldProps["slotProps"];
  sx?: TextFieldProps["sx"];
  variant?: "filled" | "outlined" | "standard";
  ariaLabel?: string;
  id?: string;
  noValueLabel?: string | null;
};

export default function NumberField({
  value,
  disabled,
  placeholder,
  error = false,
  helperText = null,
  noValueLabel,
  "data-test-id": dataTestId,
  ariaLabel,
  slotProps,
  ...props
}: NumberFieldArgs): React.ReactNode {
  const { t } = useTranslation("common");
  /*
   * A number input empties a value outside its grammar, such as a stored
   * `0x1F`, so such a value is shown as text instead. The pattern keeps
   * `checkValidity()` false until an edit is a number the input accepts, at
   * which point the input is a number input again.
   */
  const asText = typeof value === "string" && value !== "" && !isInputNumber(value);
  return disabled && value === "" ? (
    <NoValue label={noValueLabel ?? t("values.none")} />
  ) : (
    <TextField
      data-test-id={dataTestId}
      type={asText ? "text" : "number"}
      error={error}
      disabled={disabled}
      placeholder={placeholder}
      helperText={helperText}
      value={value}
      {...props}
      variant={props.variant ?? "standard"}
      onInput={(e) => {
        /*
         * onChange only fires if the field is in a valid state and so it would
         * be impossible to show an error state if the user inputted an invalid
         * input like "2e" or a value that does not adhere to the min/max/step
         * rules. Instead, by using onInput, it always fires and callers of
         * this component can use `target.checkValidity()` inside their
         * onChange props to check whether the user's current input is valid
         * even if `target.value` is the empty string.
         */
        props.onChange?.(e as unknown as React.ChangeEvent<HTMLInputElement>);
      }}
      onChange={() => {}}
      slotProps={{
        ...slotProps,
        htmlInput: {
          /*
           * This has to be text because "decimal" and "numeric" do not guarantee
           * a minus key, and most of numerical field support negative values.
           */
          inputMode: "text",
          lang: "en", // force dot in decimal numbers in compatible browsers
          "aria-label": ariaLabel,
          ...(asText ? { pattern: INPUT_NUMBER_PATTERN } : {}),
          ...slotProps?.htmlInput,
        },
      }}
    />
  );
}
