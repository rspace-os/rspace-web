import { createContext, useContext, useId, useLayoutEffect, useRef } from "react";

type DraftState = {
  /** The sections with unsaved changes; the draft is dirty while there are any. */
  changedSections: readonly string[];
  /** False while the form cannot be saved as it stands. The invalid control carries `aria-invalid="true"`. */
  valid: boolean;
  pending: boolean;
  /** The last save succeeded and nothing has changed since. */
  saved: boolean;
  /** The last save failed. The form shows why in a `role="alert"` element. */
  failed: boolean;
};

export type SettingsDraft = DraftState & {
  formId: string;
  discard: () => void;
};

export type RegisterDraft = (id: string, draft: SettingsDraft | undefined) => void;

export const SettingsDraftsContext = createContext<RegisterDraft | null>(null);

/**
 * Connects a form inside `SettingsLayout` to the shared save bar and the section menu's unsaved markers. Give the
 * form the returned id: Save submits it, so its own `onSubmit` still validates and saves.
 */
export function useSettingsDraft({
  changedSections,
  valid,
  pending,
  saved,
  failed,
  onDiscard,
}: DraftState & { onDiscard: () => void }): string {
  const register = useContext(SettingsDraftsContext);
  if (!register) throw new Error("useSettingsDraft must be used inside SettingsLayout");
  const formId = useId();
  const discard = useRef(onDiscard);
  useLayoutEffect(() => {
    discard.current = onDiscard;
  }, [onDiscard]);
  const changed = changedSections.join(" ");
  useLayoutEffect(() => {
    register(formId, {
      formId,
      changedSections: changed ? changed.split(" ") : [],
      valid,
      pending,
      saved,
      failed,
      discard: () => discard.current(),
    });
  }, [register, formId, changed, valid, pending, saved, failed]);
  useLayoutEffect(() => () => register(formId, undefined), [register, formId]);
  return formId;
}

/** Keeps Enter saving a form that has no Save button of its own. */
export function SubmitOnEnter() {
  return <button type="submit" hidden />;
}
