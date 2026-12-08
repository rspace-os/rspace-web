import { mergeProps } from "@base-ui/react/merge-props";
import { useRender } from "@base-ui/react/use-render";
import { cn } from "@/modules/common/utils/cn";

/**
 * Label/control rows that stack until the group's own container is wide enough for a shared 12rem label column.
 * `className` goes on the container; `render` swaps the grid element, such as `<dl />` for a read-out or
 * `<fieldset />` for grouped settings. Its own class names are appended, not merged, so set the row spacing with
 * `density`.
 */
export function InlineFieldGroup({
  className,
  density = "comfortable",
  render,
  ...props
}: useRender.ComponentProps<"div"> & { density?: "comfortable" | "compact" }) {
  const grid = useRender({
    defaultTagName: "div",
    render,
    props: mergeProps<"div">(
      {
        className: cn(
          "grid min-w-0 gap-x-8 @md/inline-fields:grid-cols-[12rem_minmax(0,1fr)]",
          density === "compact" ? "gap-y-2" : "gap-y-4",
        ),
      },
      props,
    ),
  });
  return <div className={cn("@container/inline-fields min-w-0", className)}>{grid}</div>;
}

/**
 * A label/control pair in an {@link InlineFieldGroup}: stacked when narrow, the group's two columns when wide.
 * `gap-1` replaces `Field`'s own gap in the merge; once wide, `column-gap: normal` makes the subgrid use the group's
 * gutter, so every row starts its control at the same x. A compact `FieldGroup` around the group would outrank that
 * reset.
 */
export const inlineFieldRowClassName =
  "grid gap-1 @md/inline-fields:col-span-full @md/inline-fields:grid-cols-subgrid @md/inline-fields:gap-x-[normal]";

/** For blocks in an {@link InlineFieldGroup} that are not label/control pairs, such as sections, so they span both columns. */
export const inlineFieldSpanClassName = "@md/inline-fields:col-span-full";
