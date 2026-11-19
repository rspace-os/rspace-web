import Box from "@mui/material/Box";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useTranslation } from "react-i18next";
import ChoiceField from "../../../../components/Inputs/ChoiceField";
import DateField from "../../../../components/Inputs/DateField";
import NumberField from "../../../../components/Inputs/NumberField";
import RadioField from "../../../../components/Inputs/RadioField";
import ReferenceField from "../../../../components/Inputs/ReferenceField";
import StringField from "../../../../components/Inputs/StringField";
import TextField from "../../../../components/Inputs/TextField";
import TimeField from "../../../../components/Inputs/TimeField";
import UriField from "../../../../components/Inputs/UriField";
import type { GalleryFile } from "../../../../eln/gallery/useGalleryListing";
import type { Field } from "../../../../stores/definitions/Field";
import type { Sample } from "../../../../stores/definitions/Sample";
import { truncateIsoTimestamp } from "../../../../stores/definitions/Units";
import type InventoryBaseRecord from "../../../../stores/models/InventoryBaseRecord";
import AttachmentField from "../../../components/Fields/Attachments/AttachmentField";
import useShownTemplateFields from "../../../components/Fields/useShownTemplateFields";
import FormField from "../../../components/Inputs/FormField";
import LinkFieldValue from "./LinkFieldValue";

type FieldsArgs = {
  onErrorStateChange: (fieldName: string, hasError: boolean) => void;
  // The Sample type is to get the `fields`, the InventoryBaseRecord type is for AttachmentField's `fieldOwner` prop
  sample: Sample & InventoryBaseRecord;
};

function Fields({ onErrorStateChange: reportErrorState, sample }: FieldsArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const { shownFields, announcer, wrapField, hiddenByValues, onErrorStateChange } = useShownTemplateFields(
    sample,
    reportErrorState,
  );
  const renderField = (field: Field) => {
    // a field the values hide is on screen only while it holds focus, and is not checked
    const checked = !hiddenByValues(field);
    const mandatory = checked && field.mandatory;
    const commonProps = {
      disabled: !sample.isFieldEditable("fields"),
      label: field.name,
      error: checked && ((field.mandatory && !field.hasContent) || field.error),
      helperText: mandatory
        ? "This field is mandatory. Please enter a value."
        : checked && field.error
          ? "Invalid value. Please enter a valid value."
          : "",
      required: mandatory,
    };

    if (field.type === "attachment") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      const description = String(field.content);
      return (
        <FormField
          {...commonProps}
          key={field.name}
          /*
           * We pass both description and attachment because renderInput
           * is not a mobx observer so changes to properties on field (i.e.
           * doing something like `field.<something`) will not trigger a
           * re-rendering. As such, uploading a new file would not result
           * in it being shown in the UI until something else triggers a
           * re-rendering. By passing these via the `value` prop, all of the
           * fields will re-render when a new file is uploaded.
           */
          value={{ description, attachment: field.attachment }}
          // ID is not used because there is no singluar HTMLInputElement to attach it to
          doNotAttachIdToLabel
          renderInput={({ id: _id, value, ...props }) => (
            <AttachmentField
              {...props}
              value={value.description}
              fieldOwner={sample}
              onChange={({ target }) => {
                field.setAttributesDirty({ content: target.value });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
              attachment={value.attachment}
              onAttachmentChange={(file: GalleryFile | File) => {
                field.setAttachment(file);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "choice") {
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={field.selectedOptions ?? []}
          asFieldset
          // ID is not used because there is no singluar HTMLInputElement to attach it to
          doNotAttachIdToLabel
          renderInput={({ error: _error, id: _id, ...props }) => (
            <ChoiceField
              {...props}
              name={field.name}
              options={field.options.map(({ label, value }) => ({
                label,
                value,
                disabled: false,
                editing: false,
              }))}
              onChange={({ target }) => {
                field.setAttributesDirty({ selectedOptions: target.value });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "date") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      const value = field.content as string | Date | null;
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={value}
          renderInput={({ error: _error, ...props }) => (
            <DateField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value ? truncateIsoTimestamp(target.value, "date").orElse("NaN-NaN-NaN") : null,
                });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "number") {
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={field.content as string | number}
          renderInput={(props) => (
            <NumberField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value,
                });
                field.setError(!target.checkValidity());
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
              slotProps={{
                htmlInput: {
                  step: "any",
                },
              }}
            />
          )}
        />
      );
    }

    if (field.type === "radio") {
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={(field.selectedOptions ?? []).join("")}
          asFieldset
          // ID is not used because there is no singluar HTMLInputElement to attach it to
          doNotAttachIdToLabel
          renderInput={({ error: _error, id: _id, ...props }) => (
            <RadioField
              {...props}
              name={field.name}
              options={field.options.map(({ label, value }) => ({
                label,
                value,
                disabled: false,
                editing: false,
              }))}
              onChange={({ target }) => {
                field.setAttributesDirty({ selectedOptions: [target.value] });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "reference") {
      return <FormField {...commonProps} key={field.name} value={void 0} renderInput={() => <ReferenceField />} />;
    }

    if (field.type === "string") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={String(field.content)}
          renderInput={(props) => (
            <StringField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value,
                });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "text") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={String(field.content)}
          // ID is not used because TinyMCE does not expose an HTMLInputElement to attach it to
          doNotAttachIdToLabel
          renderInput={({ error: _error, id: _id, ...props }) => (
            <TextField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value,
                });
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "time") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      const timeValue =
        field.content instanceof Date
          ? field.content.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false })
          : String(field.content);
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={timeValue}
          renderInput={({ error: _error, ...props }) => (
            <TimeField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value,
                });
                field.setError(target.value ? Number.isNaN(Number(target.value)) : false);
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "uri") {
      if (typeof field.content === "number") throw new Error("Invalid content type");
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={String(field.content)}
          renderInput={({ error: _error, ...props }) => (
            <UriField
              {...props}
              onChange={({ target }) => {
                field.setAttributesDirty({
                  content: target.value,
                });
                field.setError(false); // URIs are strings, so isNaN is not the right validation
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error);
              }}
            />
          )}
        />
      );
    }

    if (field.type === "link") {
      return (
        <FormField
          {...commonProps}
          key={field.name}
          value={field.link?.targetGlobalId ?? ""}
          // ID is not used because there is no singular HTMLInputElement to attach it to
          doNotAttachIdToLabel
          // the field name is shown inside the link card (after "Link"), like a
          // custom Link extra-field, so the duplicate label above the card is hidden
          hideLabel
          renderInput={() => (
            <LinkFieldValue
              field={field}
              sourceGlobalId={sample.globalId ?? ""}
              disabled={!sample.isFieldEditable("fields")}
              allowFilestoreTarget
              onChange={() =>
                onErrorStateChange(`template_${field.name}`, (field.mandatory && !field.hasContent) || field.error)
              }
            />
          )}
        />
      );
    }

    return <Box key={field.name}>{t("sample.fields.unknownFieldType", { type: field.type })}</Box>;
  };
  const rendered = shownFields.map((field) => wrapField(field, renderField(field)));
  return (
    <>
      {rendered}
      {announcer}
    </>
  );
}

export default observer(Fields);
