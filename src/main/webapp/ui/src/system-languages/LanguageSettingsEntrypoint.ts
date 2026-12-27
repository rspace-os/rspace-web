/*
 * System > Configuration > Languages, the first Base UI island on a JSP page. config.jsp loads every other section
 * into #mainArea; this one renders into its own #languagesArea, in a shadow root so Tailwind's preflight and the legacy
 * Bootstrap styles never meet. The page loads only this click handler; the section and its stylesheet load when
 * Languages first opens.
 */

/** The open section lives on #languagesArea, as the page's other islands keep theirs; `unmount` is set once it renders. */
type LanguagesArea = HTMLElement & { languagesSection?: { unmount?: () => void } };

function areas() {
  return {
    mainArea: document.getElementById("mainArea"),
    languagesArea: document.getElementById("languagesArea") as LanguagesArea | null,
  };
}

function isOpen(): boolean {
  return areas().languagesArea?.languagesSection !== undefined;
}

/** Renders the section into #languagesArea and hides #mainArea; a pending legacy response then lands out of sight. */
function openLanguagesSection(): void {
  const { mainArea, languagesArea } = areas();
  if (!languagesArea) return;
  closeLanguagesSection();

  const host = document.createElement("div");
  languagesArea.replaceChildren(host);
  const shadowRoot = host.attachShadow({ mode: "open" });
  mainArea?.setAttribute("hidden", "");
  languagesArea.removeAttribute("hidden");

  const section: NonNullable<LanguagesArea["languagesSection"]> = {};
  languagesArea.languagesSection = section;
  void import("./LanguageSettingsIsland")
    .then(({ renderLanguagesSection }) => {
      // Another section may have been chosen while the module loaded.
      if (languagesArea.languagesSection === section) section.unmount = renderLanguagesSection(shadowRoot);
    })
    .catch((error: unknown) => {
      console.error("The Languages section failed to load", error);
      // Show #mainArea again, so the other sections still work; Languages again tries once more.
      if (languagesArea.languagesSection === section) closeLanguagesSection();
    });
}

/** Unmounts the section, discarding unsaved edits, and shows #mainArea again. */
export function closeLanguagesSection(): void {
  const { mainArea, languagesArea } = areas();
  if (languagesArea?.languagesSection) {
    languagesArea.languagesSection.unmount?.();
    languagesArea.languagesSection = undefined;
  }
  languagesArea?.replaceChildren();
  languagesArea?.setAttribute("hidden", "");
  mainArea?.removeAttribute("hidden");
}

/**
 * One delegated listener for the section buttons: Languages opens the section, any other button closes it. Languages
 * again, while the section is open, keeps it and its unsaved edits.
 */
function onSectionButtonClick(event: MouseEvent): void {
  if (!(event.target instanceof Element)) return;
  const button = event.target.closest(".buttonsBelowTopBar a");
  if (!button) return;
  if (button.id === "languagesLink") {
    event.preventDefault();
    if (!isOpen()) openLanguagesSection();
  } else if (isOpen()) {
    closeLanguagesSection();
  }
}

document.addEventListener("click", onSectionButtonClick);
