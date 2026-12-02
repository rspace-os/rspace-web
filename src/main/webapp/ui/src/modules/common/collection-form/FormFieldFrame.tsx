import { Field as BaseField } from "@base-ui/react/field";
import type { ReactNode } from "react";
import { Field, FieldDescription, FieldError, FieldLabel } from "@/modules/common/ui/field";

export type FrameRootProps = {
  children: ReactNode;
  className?: string;
  disabled: boolean;
  invalid: boolean;
  orientation?: "horizontal" | "vertical";
  readOnly: boolean;
};

export type FrameLabelProps = { children: ReactNode; className?: string; htmlFor?: string };
export type FrameDescriptionProps = { children: ReactNode; className?: string; id: string | undefined };
export type FrameErrorProps = { errors: readonly string[]; id: string | undefined };

export type FormFieldFrame = {
  Root: (props: FrameRootProps) => ReactNode;
  Label: (props: FrameLabelProps) => ReactNode;
  Description: (props: FrameDescriptionProps) => ReactNode;
  Error: (props: FrameErrorProps) => ReactNode;
};

/**
 * Base UI wires the label, description and error to every Base UI control inside it. Validity stays
 * with formisch: `invalid` only mirrors its errors. A control Base UI does not wire takes an explicit
 * `htmlFor` and its own `id`, `aria-describedby` and `aria-invalid`.
 */
export const baseUiFrame: FormFieldFrame = {
  Root: ({ children, className, disabled, invalid, orientation = "vertical", readOnly }) => (
    <BaseField.Root
      render={<Field orientation={orientation} className={className} />}
      invalid={invalid}
      // Disabled propagates to the controls; read-only must not, so it only drives styling.
      disabled={disabled}
      // ui/field.tsx styles key on valued attributes; Base UI's own are presence-only.
      data-invalid={String(invalid)}
      data-disabled={String(disabled || readOnly)}
    >
      {children}
    </BaseField.Root>
  ),
  Label: ({ children, className, htmlFor }) => (
    <BaseField.Label {...(htmlFor ? { htmlFor } : {})} render={<FieldLabel className={className} />}>
      {children}
    </BaseField.Label>
  ),
  Description: ({ children, className, id }) => (
    <BaseField.Description id={id} render={<FieldDescription className={className} />}>
      {children}
    </BaseField.Description>
  ),
  Error: ({ errors, id }) => {
    const messages = [...new Set(errors)];
    if (messages.length === 0) return null;
    return (
      <BaseField.Error
        id={id}
        match
        role="alert"
        data-slot="field-error"
        className="text-sm font-normal text-destructive"
      >
        {messages.length === 1 ? (
          messages[0]
        ) : (
          <ul className="ml-4 flex list-disc flex-col gap-1">
            {messages.map((message) => (
              <li key={message}>{message}</li>
            ))}
          </ul>
        )}
      </BaseField.Error>
    );
  },
};

/**
 * Array and object editors keep the plain frame: their inputs must not register as controls of an
 * outer Base UI field, so they take `id`, `describedBy` and `invalid` from props instead.
 */
export const structuredFrame: FormFieldFrame = {
  Root: ({ children, className, disabled, invalid, orientation = "vertical", readOnly }) => (
    <Field orientation={orientation} className={className} data-disabled={disabled || readOnly} data-invalid={invalid}>
      {children}
    </Field>
  ),
  Label: ({ children, className, htmlFor }) => (
    <FieldLabel htmlFor={htmlFor} className={className}>
      {children}
    </FieldLabel>
  ),
  Description: ({ children, className, id }) => (
    <FieldDescription id={id} className={className}>
      {children}
    </FieldDescription>
  ),
  Error: ({ errors, id }) => <FieldError id={id} errors={errors.map((message) => ({ message }))} />,
};
