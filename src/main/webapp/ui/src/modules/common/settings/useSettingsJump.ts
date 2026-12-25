import { type RefObject, useCallback, useEffect, useRef, useState } from "react";
import type { SettingsEntry } from "./settingsSearch";

/** How far below the top of the window a section counts as reached while the page is at its top. */
const READ_LINE = 160;

const reducedMotion = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/** Resolves once `element` has stopped moving in the window, whichever ancestor scrolls. */
function settled(element: HTMLElement): Promise<void> {
  return new Promise((resolve) => {
    const started = performance.now();
    let last = element.getBoundingClientRect().top;
    let movedAt = started;
    const tick = (now: number) => {
      const top = element.getBoundingClientRect().top;
      if (top !== last) {
        last = top;
        movedAt = now;
      }
      if (now - movedAt > 120 || now - started > 3000) resolve();
      else requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  });
}

/** The control to focus in a setting: the chosen option of a radio group, else the first one that takes focus. */
function controlIn(target: HTMLElement): HTMLElement | null {
  const focusable =
    ':is(input, select, textarea, button, a[href], [tabindex]):not(:disabled, [aria-hidden="true"], [aria-disabled="true"], [tabindex="-1"])';
  if (target.matches(focusable)) return target;
  return (
    target.querySelector<HTMLElement>(
      ':is(input[type="radio"]:checked, [role="radio"][aria-checked="true"]):not(:disabled, [aria-hidden="true"], [aria-disabled="true"])',
    ) ?? target.querySelector<HTMLElement>(focusable)
  );
}

function focusText(element: HTMLElement): void {
  if (!element.hasAttribute("tabindex")) element.tabIndex = -1;
  element.focus({ preventScroll: true });
}

/** Draws a box around `target` that fades after two seconds. An overlay leaves the setting's own layout alone. */
function highlight(overlay: HTMLElement, target: HTMLElement): void {
  const outer = overlay.getBoundingClientRect();
  const inner = target.getBoundingClientRect();
  const box = document.createElement("div");
  box.className =
    "absolute rounded-sm bg-primary/8 ring-2 ring-primary/60 forced-colors:outline-2 forced-colors:outline-[Highlight]";
  Object.assign(box.style, {
    left: `${inner.left - outer.left - 8}px`,
    top: `${inner.top - outer.top - 6}px`,
    width: `${inner.width + 16}px`,
    height: `${inner.height + 12}px`,
  });
  overlay.replaceChildren(box);
  const frames = reducedMotion()
    ? [{ opacity: 1 }, { opacity: 1 }]
    : [{ opacity: 0 }, { opacity: 1, offset: 0.1 }, { opacity: 1, offset: 0.7 }, { opacity: 0 }];
  box.animate(frames, { duration: 2000, easing: "ease-out" }).addEventListener("finish", () => box.remove());
}

/**
 * Tracks which section is being read and moves to sections and settings. `content` holds the `data-settings-section`
 * and `data-setting` elements; `overlay` covers it and holds the highlight. Everything is looked up inside `content`,
 * so this works in a shadow root and in any scrolling ancestor.
 */
export function useSettingsJump(
  content: RefObject<HTMLElement | null>,
  overlay: RefObject<HTMLElement | null>,
  sectionIds: readonly string[],
) {
  const [active, setActive] = useState(sectionIds[0]);
  const latestJump = useRef(0);
  const jumping = useRef(false);
  const key = sectionIds.join(" ");

  const readPosition = useCallback(() => {
    const element = content.current;
    if (!element || jumping.current) return;
    const { top, height } = element.getBoundingClientRect();
    // The reading line moves down the window as the page scrolls, so short last sections are reached too.
    const travel = height - window.innerHeight;
    const progress = travel > 0 ? Math.min(1, Math.max(0, -top / travel)) : 0;
    const line = READ_LINE + progress * (window.innerHeight - READ_LINE);
    const ids = key.split(" ");
    const reached = ids.findLast((id) => {
      const section = element.querySelector(`[data-settings-section="${id}"]`);
      return section !== null && section.getBoundingClientRect().top <= line;
    });
    setActive(reached ?? ids[0]);
  }, [content, key]);

  useEffect(() => {
    readPosition();
    // Capture also sees the scrolling of an ancestor other than the document.
    window.addEventListener("scroll", readPosition, { passive: true, capture: true });
    window.addEventListener("resize", readPosition);
    return () => {
      window.removeEventListener("scroll", readPosition, { capture: true });
      window.removeEventListener("resize", readPosition);
    };
  }, [readPosition]);

  /** Scrolls to `target` and resolves to whether it arrived, rather than being replaced by a later jump. */
  const scrollTo = useCallback(
    async (target: HTMLElement, block: ScrollLogicalPosition): Promise<boolean> => {
      latestJump.current += 1;
      const jump = latestJump.current;
      jumping.current = true;
      overlay.current?.replaceChildren();
      const section = target.closest<HTMLElement>(
        key
          .split(" ")
          .map((id) => `[data-settings-section="${id}"]`)
          .join(","),
      );
      if (section?.dataset.settingsSection) setActive(section.dataset.settingsSection);
      target.scrollIntoView({ behavior: reducedMotion() ? "instant" : "smooth", block });
      await settled(target);
      if (jump !== latestJump.current) return false;
      jumping.current = false;
      return true;
    },
    [overlay, key],
  );

  const goToSection = useCallback(
    (id: string) => {
      const section = content.current?.querySelector<HTMLElement>(`[data-settings-section="${id}"]`);
      if (!section) return;
      void scrollTo(section, "start");
      focusText(section.querySelector<HTMLElement>("h1, h2, h3, h4, legend") ?? section);
    },
    [content, scrollTo],
  );

  /** Shows `target`, focuses its control, and highlights it on arrival. */
  const goToElement = useCallback(
    async (target: HTMLElement) => {
      const arrived = scrollTo(target, target.offsetHeight > window.innerHeight / 2 ? "start" : "center");
      const control = controlIn(target);
      if (control) control.focus({ preventScroll: true });
      else focusText(target);
      if ((await arrived) && target.isConnected && overlay.current) highlight(overlay.current, target);
    },
    [overlay, scrollTo],
  );

  const findSetting = useCallback(
    (id: string) => content.current?.querySelector<HTMLElement>(`[data-setting="${id}"]`) ?? null,
    [content],
  );

  /** Whether the setting that `entry` requires is hiding or disabling it now. */
  const isBlocked = useCallback(
    (entry: SettingsEntry) => {
      if (!entry.requires) return false;
      const target = findSetting(entry.id);
      return target === null || controlIn(target) === null;
    },
    [findSetting],
  );

  const goToEntry = useCallback(
    (entry: SettingsEntry) => {
      const target = findSetting(entry.requires && isBlocked(entry) ? entry.requires.setting : entry.id);
      if (target) void goToElement(target);
      else if (entry.section) goToSection(entry.section);
    },
    [findSetting, isBlocked, goToElement, goToSection],
  );

  return { active, goToSection, goToEntry, goToElement, isBlocked };
}
