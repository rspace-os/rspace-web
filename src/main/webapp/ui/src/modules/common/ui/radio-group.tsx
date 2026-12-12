import { Radio as RadioPrimitive } from "@base-ui/react/radio";
import { RadioGroup as RadioGroupPrimitive } from "@base-ui/react/radio-group";
import { cva, type VariantProps } from "class-variance-authority";

import { cn } from "@/modules/common/utils/cn";

function RadioGroup({ className, ...props }: RadioGroupPrimitive.Props) {
  return <RadioGroupPrimitive data-slot="radio-group" className={cn("grid w-full gap-3", className)} {...props} />;
}

const radioGroupItemVariants = cva(
  "group/radio-group-item peer relative flex aspect-square size-4 shrink-0 rounded-full border border-muted-foreground bg-input/90 outline-none group-has-[:focus-visible]/field-label:not-data-checked:border-muted-foreground group-has-[:focus-visible]/field-label:data-checked:border-primary group-has-[:focus-visible]/field-label:ring-0 after:absolute after:-inset-x-3 after:-inset-y-2 focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/30 disabled:cursor-not-allowed disabled:opacity-50 data-disabled:cursor-not-allowed data-disabled:opacity-50 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20 dark:aria-invalid:border-destructive/50 dark:aria-invalid:ring-destructive/40 data-checked:border-primary",
  {
    variants: {
      variant: {
        default: "data-checked:bg-primary data-checked:text-primary-foreground",
        /** A whole card is the radio: its content goes in `children`. */
        card: "aspect-auto size-auto min-h-20 w-full cursor-pointer items-start justify-start gap-3 rounded-sm bg-card p-4 text-left text-card-foreground shadow-sm transition-colors after:hidden data-checked:border-primary/40 data-checked:bg-primary/5 dark:data-checked:bg-primary dark:data-checked:text-primary-foreground",
      },
    },
    defaultVariants: {
      variant: "default",
    },
  },
);

function RadioGroupItem({
  children,
  className,
  variant,
  ...props
}: RadioPrimitive.Root.Props & VariantProps<typeof radioGroupItemVariants>) {
  return (
    <RadioPrimitive.Root
      data-slot="radio-group-item"
      className={cn(radioGroupItemVariants({ variant }), className)}
      {...props}
    >
      <RadioPrimitive.Indicator data-slot="radio-group-indicator" className="flex size-4 items-center justify-center">
        <span className="absolute top-1/2 left-1/2 size-2 -translate-x-1/2 -translate-y-1/2 rounded-full bg-primary-foreground dark:size-2.5" />
      </RadioPrimitive.Indicator>
      {children}
    </RadioPrimitive.Root>
  );
}

export { RadioGroup, RadioGroupItem };
