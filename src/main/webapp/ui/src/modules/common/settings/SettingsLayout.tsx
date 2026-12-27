import { type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { Separator } from "@/modules/common/ui/separator";
import { cn } from "@/modules/common/utils/cn";
import { SettingsSaveBar } from "./SettingsSaveBar";
import { SettingsSearch } from "./SettingsSearch";
import { type RegisterDraft, type SettingsDraft, SettingsDraftsContext } from "./settingsDrafts";
import type { SettingsEntry, SettingsSection } from "./settingsSearch";
import { useSettingsJump } from "./useSettingsJump";

/**
 * A settings page with a search box that jumps to a setting, a section menu that follows the scroll position, and one
 * save bar for every form on the page. The page keeps its own headings, fields and saving:
 *
 * - mark each section's element with `data-settings-section={id}` and give it a heading or legend;
 * - mark the block around each setting's label and control with `data-setting={id}`;
 * - call `useSettingsDraft` in the component that owns each form.
 *
 * A page short enough to need no search or menu leaves out `sections` and `entries`, and gets only the save bar.
 *
 * It needs no router and renders inside a shadow root as well as the app. A sticky page header is cleared through
 * `--app-header-height`.
 */
export function SettingsLayout({
  sections = [],
  entries = [],
  children,
}: {
  sections?: readonly SettingsSection[];
  entries?: readonly SettingsEntry[];
  children: ReactNode;
}) {
  const hasSidebar = sections.length > 0;
  const content = useRef<HTMLDivElement>(null);
  const overlay = useRef<HTMLDivElement>(null);
  const lastControl = useRef<HTMLElement>(null);
  const [drafts, setDrafts] = useState<ReadonlyMap<string, SettingsDraft>>(() => new Map());
  const register = useCallback<RegisterDraft>((id, draft) => {
    setDrafts((current) => {
      const next = new Map(current);
      if (draft) next.set(id, draft);
      else next.delete(id);
      return next;
    });
  }, []);
  const draftList = useMemo(() => [...drafts.values()], [drafts]);
  const { active, goToSection, goToEntry, goToElement, isBlocked } = useSettingsJump(
    content,
    overlay,
    sections.map(({ id }) => id),
  );

  useEffect(() => {
    const element = content.current;
    const remember = ({ target }: FocusEvent) => {
      if (target instanceof HTMLElement && target.closest("form")) lastControl.current = target;
    };
    element?.addEventListener("focusin", remember);
    return () => element?.removeEventListener("focusin", remember);
  }, []);

  return (
    <div className="@container/settings">
      <div
        className={cn(
          "grid gap-x-8 gap-y-4",
          hasSidebar
            ? "[--settings-top:calc(var(--app-header-height,0px)+7rem)] @3xl/settings:grid-cols-[15rem_auto_minmax(0,1fr)] @3xl/settings:[--settings-top:calc(var(--app-header-height,0px)+1.5rem)]"
            : "[--settings-top:calc(var(--app-header-height,0px)+1.5rem)]",
        )}
      >
        {hasSidebar ? (
          <>
            <div className="sticky top-[var(--app-header-height,0px)] z-20 min-w-0 space-y-2 bg-background py-2 @3xl/settings:top-(--settings-top) @3xl/settings:space-y-3 @3xl/settings:self-start @3xl/settings:py-0">
              <SettingsSearch entries={entries} sections={sections} isBlocked={isBlocked} onChoose={goToEntry} />
              <SectionMenu
                sections={sections}
                active={active}
                changed={new Set(draftList.flatMap((draft) => draft.changedSections))}
                onChoose={goToSection}
              />
            </div>
            <Separator orientation="vertical" className="hidden w-px self-stretch @3xl/settings:block" />
          </>
        ) : null}
        <div
          ref={content}
          // The scroll margins keep headings and focused controls clear of the sticky menu and the save bar.
          className="relative max-w-2xl min-w-0 [&_:is(input,button,a,select,textarea,[tabindex],[data-setting],[data-settings-section])]:scroll-mt-(--settings-top) [&_:is(input,button,a,select,textarea,[tabindex])]:scroll-mb-24"
        >
          <SettingsDraftsContext value={register}>{children}</SettingsDraftsContext>
          <div ref={overlay} aria-hidden="true" className="pointer-events-none absolute inset-0" />
          <SettingsSaveBar
            drafts={draftList}
            lastControl={lastControl}
            onShow={(element) => void goToElement(element.closest<HTMLElement>("[data-setting]") ?? element)}
          />
        </div>
      </div>
    </div>
  );
}

function SectionMenu({
  sections,
  active,
  changed,
  onChoose,
}: {
  sections: readonly SettingsSection[];
  active: string | undefined;
  changed: ReadonlySet<string>;
  onChoose: (id: string) => void;
}) {
  const { t } = useTranslation("common");
  const menu = useRef<HTMLElement>(null);
  useEffect(() => {
    // On a narrow page the menu scrolls sideways: keep the current section in view without moving the page.
    const strip = menu.current;
    const item = strip?.querySelector<HTMLElement>(`[data-section="${active}"]`);
    if (!strip || !item) return;
    const bounds = strip.getBoundingClientRect();
    const box = item.getBoundingClientRect();
    if (box.left < bounds.left || box.right > bounds.right) strip.scrollLeft += box.left - bounds.left - 8;
  }, [active]);
  return (
    <nav
      ref={menu}
      aria-label={t("settingsPage.sections")}
      className="flex gap-1 overflow-x-auto p-0.5 @3xl/settings:grid"
    >
      {sections.map(({ id, title, icon: Icon }) => (
        <button
          key={id}
          type="button"
          data-section={id}
          aria-current={active === id ? "location" : undefined}
          onClick={() => onChoose(id)}
          className="flex shrink-0 items-center gap-2 rounded-sm px-3 py-2 text-left text-sm text-muted-foreground outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring aria-[current]:bg-muted aria-[current]:font-medium aria-[current]:text-foreground forced-colors:aria-[current]:outline-2"
        >
          <Icon aria-hidden="true" className="size-4 shrink-0" />
          {title}
          {changed.has(id) ? (
            <>
              <span
                aria-hidden="true"
                className="ml-auto size-2 shrink-0 rounded-full bg-primary forced-colors:border"
              />
              <span className="sr-only">{t("settingsPage.sectionUnsaved")}</span>
            </>
          ) : null}
        </button>
      ))}
    </nav>
  );
}
