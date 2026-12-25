import { CheckIcon, SaveIcon } from "lucide-react";
import { type RefObject, useEffect, useRef } from "react";
import { useTranslation } from "react-i18next";
import { Button } from "@/modules/common/ui/button";
import { cn } from "@/modules/common/utils/cn";
import type { SettingsDraft } from "./settingsDrafts";

type Root = Document | ShadowRoot;

/** The document or shadow root `element` is in, which is where its forms and focus are found. */
function rootOf(element: HTMLElement | null): Root | null {
  const root = element?.getRootNode();
  return root instanceof Document || root instanceof ShadowRoot ? root : null;
}

function formOf(root: Root | null, draft: SettingsDraft): HTMLFormElement | null {
  const form = root?.getElementById(draft.formId);
  return form instanceof HTMLFormElement ? form : null;
}

const isDirty = (draft: SettingsDraft) => draft.changedSections.length > 0;

/**
 * Saves or discards every unsaved form on the page. It appears with the first change, shows "Saved" for two seconds,
 * then fades out, and hands focus back to `lastControl`, because its own buttons are disabled by then.
 */
export function SettingsSaveBar({
  drafts,
  lastControl,
  onShow,
}: {
  drafts: readonly SettingsDraft[];
  lastControl: RefObject<HTMLElement | null>;
  onShow: (element: HTMLElement) => void;
}) {
  const { t } = useTranslation("common");
  const bar = useRef<HTMLDivElement>(null);
  const changed = drafts.filter(isDirty);
  const dirty = changed.length > 0;
  const pending = drafts.some((draft) => draft.pending);
  const saved = !dirty && !pending && drafts.some((draft) => draft.saved);
  const invalid = changed.find((draft) => !draft.valid);
  const problem = pending ? undefined : (invalid ?? drafts.find((draft) => draft.failed));
  const visible = dirty || pending || problem !== undefined;

  useEffect(() => {
    if (visible) return;
    const root = rootOf(bar.current);
    if (!root) return;
    // A disabled button drops focus to the page in some browsers and keeps it in others.
    const focus = root.activeElement;
    if (focus === null || focus === document.body || bar.current?.contains(focus)) {
      lastControl.current?.focus({ preventScroll: true });
    }
  }, [visible, lastControl]);

  const showProblem = () => {
    const form = problem && formOf(rootOf(bar.current), problem);
    const place =
      form?.querySelector<HTMLElement>('[aria-invalid="true"]') ??
      form?.querySelector<HTMLElement>('[role="alert"]:not(:empty)');
    if (place) onShow(place);
  };

  let message: string = t("settingsPage.unsaved");
  if (invalid) message = t("settingsPage.invalid");
  else if (problem) message = t("settingsPage.failed");
  else if (saved) message = t("settingsPage.saved");

  return (
    <>
      <p role="status" className="sr-only">
        {visible || saved ? message : null}
      </p>
      <div
        ref={bar}
        className={cn(
          "sticky bottom-4 z-10 mx-auto mt-8 flex w-fit max-w-full flex-wrap items-center justify-end gap-2 rounded-sm border bg-card py-2 pr-2 pl-4 text-sm text-card-foreground shadow-lg transition-[opacity,visibility] duration-300",
          !visible && "pointer-events-none invisible opacity-0",
          saved && "delay-2000",
        )}
      >
        <span aria-hidden="true" className={cn("mr-1", problem && "text-destructive")}>
          {message}
        </span>
        {problem ? (
          <Button type="button" variant="outline" size="sm" onClick={showProblem}>
            {t("settingsPage.show")}
          </Button>
        ) : null}
        <Button
          type="button"
          variant="ghost"
          size="sm"
          disabled={!dirty || pending}
          onClick={() => {
            for (const draft of changed) draft.discard();
          }}
        >
          {t("settingsPage.discard")}
        </Button>
        <Button
          type="button"
          size="sm"
          variant={saved ? "saved" : "default"}
          disabled={!dirty || pending || invalid !== undefined}
          aria-busy={pending}
          onClick={() => {
            for (const draft of changed) formOf(rootOf(bar.current), draft)?.requestSubmit();
          }}
        >
          {saved ? <CheckIcon aria-hidden="true" /> : <SaveIcon aria-hidden="true" />}
          {saved ? t("settingsPage.saved") : t("actions.save")}
        </Button>
      </div>
    </>
  );
}
