import type { Namespace } from "i18next";
import { useId } from "react";
import { useTranslation } from "react-i18next";
import { collectionText } from "@/modules/common/collection/config";
import { Card, CardContent, CardHeader } from "@/modules/common/ui/card";
import { Separator } from "@/modules/common/ui/separator";
import { cn } from "@/modules/common/utils/cn";
import { inlineFieldSpanClassName } from "../InlineFieldGroup";
import { RenderFields } from "../RenderFields";
import type { FieldLayout, NestedFieldsProps, SectionFieldConfig } from "../RenderFields.types";

export function SectionField<TDocument extends Record<string, unknown>>({
  fieldConfig: { fields, labelKey, variant },
  layout,
  ...nestedProps
}: NestedFieldsProps & { fieldConfig: SectionFieldConfig<TDocument>; layout: FieldLayout }) {
  const { t } = useTranslation<Namespace>("common");
  const keyText = collectionText(t);
  const headingId = `${useId()}-heading`;

  return (
    <Card
      size="sm"
      role="group"
      aria-labelledby={headingId}
      className={cn(
        "shadow-none",
        variant === "transparent" && "border-0 bg-transparent ring-0",
        layout === "inline" && inlineFieldSpanClassName,
      )}
    >
      <CardHeader className="gap-0">
        <h2 id={headingId} className="text-xs font-semibold tracking-wide uppercase">
          {keyText(labelKey)}
        </h2>
        <Separator className="mt-1 border-border border-t bg-transparent" />
      </CardHeader>
      <CardContent>
        <RenderFields {...nestedProps} fields={fields} layout={layout} />
      </CardContent>
    </Card>
  );
}
