import CloseIcon from "@mui/icons-material/Close";
import SettingsIcon from "@mui/icons-material/Settings";
import Box from "@mui/material/Box";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useTranslation } from "react-i18next";
import IconButtonWithTooltip from "../../../../components/IconButtonWithTooltip";
import NumberField from "../../../../components/Inputs/NumberField";
import TextField from "../../../../components/Inputs/TextField";
import NoValue from "../../../../components/NoValue";
import type Result from "../../../../stores/models/InventoryBaseRecord";
import { objectKey } from "../../../../util/objectKey";
import FormField from "../../../components/Inputs/FormField";
import LinkField from "../Link/LinkField";
import NewField from "./NewField";
import UpdateField from "./UpdateField";

type ExtraFieldsArgs = {
  onErrorStateChange: (fieldIdentifier: string, newErrorState: boolean) => void;
  result: Result;
};

const EachField = observer(
  ({ editable, onErrorStateChange, result }: ExtraFieldsArgs & { editable: boolean }): React.ReactNode => {
    const { t } = useTranslation("inventory");
    const extraFieldsDisabled = !editable;
    return result.visibleExtraFields.map((ef, i) => (
      // the key must be stable while the field is edited: keying by the
      // user-editable name would remount the editor (dropping focus and
      // local state) whenever a rename commits, and two unsaved fields can
      // both briefly be named ""
      <div key={ef.id !== null ? `field-${ef.id}` : `unsaved-${objectKey(ef)}`} aria-live="polite">
        {ef.editing ? (
          <UpdateField extraField={ef} index={i} record={result} />
        ) : ef.type === "Link" ? (
          <Box sx={{ mt: 1, position: "relative" }}>
            {!extraFieldsDisabled && (
              <div
                style={{
                  position: "absolute",
                  top: 0,
                  right: 0,
                  zIndex: 1,
                }}
              >
                <IconButtonWithTooltip
                  title={t("fields.extraFields.fieldSettings")}
                  size="small"
                  onClick={() => ef.setEditing(true)}
                  icon={<SettingsIcon fontSize="small" />}
                />
                <IconButtonWithTooltip
                  title={t("fields.extraFields.deleteField")}
                  size="small"
                  onClick={() => result.removeExtraField(ef.id, result.extraFields.indexOf(ef))}
                  icon={<CloseIcon fontSize="small" />}
                />
              </div>
            )}
            {ef.link?.targetGlobalId || ef.link?.filestoreTarget ? (
              <LinkField name={ef.name} link={ef.link} editable={editable} />
            ) : (
              // a Link row can exist before its link payload does; the
              // settings affordance above still lets the user set one
              <NoValue label={t("fields.extraFields.noLinkSet")} />
            )}
          </Box>
        ) : ef.type === "Number" ? (
          <FormField
            label={ef.name}
            disabled={!editable}
            value={ef.content}
            renderInput={(props) => (
              <>
                {extraFieldsDisabled ? null : (
                  <Box
                    sx={{
                      position: "absolute",
                      top: 0,
                      right: 0,
                    }}
                  >
                    <IconButtonWithTooltip
                      title={t("fields.extraFields.fieldSettings")}
                      size="small"
                      onClick={() => ef.setEditing(true)}
                      icon={<SettingsIcon fontSize="small" />}
                    />
                    <IconButtonWithTooltip
                      title={t("fields.extraFields.deleteField")}
                      size="small"
                      onClick={() => result.removeExtraField(ef.id, result.extraFields.indexOf(ef))}
                      icon={<CloseIcon fontSize="small" />}
                    />
                  </Box>
                )}
                <NumberField
                  {...props}
                  slotProps={{
                    htmlInput: {
                      step: "any",
                    },
                  }}
                  onChange={(e) => {
                    console.debug(e);
                    const { target } = e;
                    ef.setInvalidInput(!target.checkValidity());
                    ef.setAttributesDirty({ content: target.value });
                    onErrorStateChange(`extra_${ef.name}`, ef.invalidInput);
                  }}
                />
              </>
            )}
            error={ef.invalidInput}
            helperText={t("fields.extraFields.validNumber")}
          />
        ) : (
          <FormField
            label={ef.name}
            disabled={!editable}
            value={ef.content}
            // ID is not used because TinyMCE does not expose an HTMLInputElement to attach it to
            doNotAttachIdToLabel
            renderInput={({ error: _error, id: _id, ...props }) => (
              <>
                {extraFieldsDisabled ? null : (
                  <Box
                    sx={{
                      position: "absolute",
                      top: 0,
                      right: 0,
                    }}
                  >
                    <IconButtonWithTooltip
                      title={t("fields.extraFields.fieldSettings")}
                      size="small"
                      onClick={() => ef.setEditing(true)}
                      icon={<SettingsIcon fontSize="small" />}
                    />
                    <IconButtonWithTooltip
                      title={t("fields.extraFields.deleteField")}
                      size="small"
                      onClick={() => result.removeExtraField(ef.id, result.extraFields.indexOf(ef))}
                      icon={<CloseIcon fontSize="small" />}
                    />
                  </Box>
                )}
                <Box sx={{ mt: 1 }}>
                  <TextField
                    {...props}
                    onChange={({ target }) => {
                      ef.setAttributesDirty({ content: target.value });
                      onErrorStateChange(`extra_${ef.name}`, ef.content.length > 250 || ef.invalidInput);
                    }}
                  />
                </Box>
              </>
            )}
            maxLength={250}
            error={ef.content.length > 250 || ef.invalidInput}
            helperText={t("fields.extraFields.maxCharacters", { max: 250 })}
          />
        )}
      </div>
    ));
  },
);

function ExtraFields({ onErrorStateChange, result }: ExtraFieldsArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const editable = result.isFieldEditable("extraFields");
  const extraFields = result.extraFields;
  return (
    <>
      {extraFields.length > 0 ? (
        <EachField editable={editable} onErrorStateChange={onErrorStateChange} result={result} />
      ) : (
        <Box sx={{ mt: 2, mb: 1 }}>
          <NoValue label={t("fields.extraFields.noMoreFields")} />
        </Box>
      )}
      {editable && <NewField record={result} />}
    </>
  );
}

export default observer(ExtraFields);
