import type { Namespace } from "i18next";
import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import type { CollectionTranslationKey, FieldOrigin, LabelText, RelationshipLabel } from "./config";

type FieldLabelInput = {
  labelKey?: CollectionTranslationKey;
  label?: string;
  derivedLabel?: LabelText;
  origin?: Pick<FieldOrigin, "sourceLabel" | "via">;
};

/**
 * Translates a collection key. i18next's overloads infer the result from a literal key, which a value typed as the
 * whole key union defeats (see `lazyT`), so the key goes through a plain signature; its own type still checks it.
 */
export function useCollectionText(): (key: CollectionTranslationKey) => string {
  const { t } = useTranslation<Namespace>("common");
  return t as (key: string) => string;
}

export function useFieldLabels() {
  const { t } = useTranslation<Namespace>("common");
  const keyText = useCollectionText();

  return useMemo(() => {
    const text = (label: LabelText): string => ("text" in label ? label.text : keyText(label.key));
    const relationshipLabel = (via: RelationshipLabel, label: string) => {
      const owner = text(via.label);
      return owner === "" ? label : t("tableList.fields.hierarchicalLabel", { owner, field: label });
    };
    const ownFieldLabel = (field: FieldLabelInput): string => {
      if (field.derivedLabel) return text(field.derivedLabel);
      if (field.labelKey === undefined) return "";
      return keyText(field.labelKey);
    };
    const fieldLabel = (field: FieldLabelInput): string => {
      if (field.label !== undefined) return field.label;

      const ownLabel = ownFieldLabel(field);
      const via = field.origin?.via;
      return via ? relationshipLabel(via, ownLabel) : ownLabel;
    };
    const fieldOptionLabel = (field: FieldLabelInput): string => {
      const label = fieldLabel(field);
      const source = field.origin?.sourceLabel;
      return source ? t("tableList.fields.labelWithSource", { label, source }) : label;
    };
    return { text, fieldLabel, fieldOptionLabel };
  }, [t, keyText]);
}
