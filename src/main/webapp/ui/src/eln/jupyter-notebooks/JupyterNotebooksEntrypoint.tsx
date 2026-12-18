import DOMPurify from "dompurify";
import type { Root } from "react-dom/client";
import i18n from "@/modules/common/i18n";

type WrapperState = {
  fileIds: string[];
  status: "idle" | "loading" | "loaded";
  disposed: boolean;
  roots: Root[];
};

// One entry per `.jupyter_notebooks_contents` wrapper; owns the React roots mounted into it.
const wrappers = new Map<Element, WrapperState>();

function getFieldButton(fieldId: string | null): HTMLElement | null {
  return fieldId == null ? null : document.getElementById(`jupyter_notebooks_button_${fieldId}`);
}

function showElement(element: HTMLElement, defaultDisplay = "block") {
  element.hidden = false;
  element.style.display = "";
  if (window.getComputedStyle(element).display === "none") {
    element.style.display = defaultDisplay;
  }
}

function toggleElement(element: HTMLElement) {
  if (isHidden(element)) {
    showElement(element);
    return;
  }

  element.style.display = "none";
}

function findJupyterNotebookContents(root: Element): Element[] {
  const matches: Element[] = [];

  if (root.classList.contains("jupyter_notebooks_contents")) {
    matches.push(root);
  }

  matches.push(...root.querySelectorAll(".jupyter_notebooks_contents"));

  return matches;
}

function getJupyterDivsUntil(
  start: Element | null,
  stop: (element: Element) => boolean,
  direction: "next" | "previous",
): Element[] {
  const matches: Element[] = [];
  let current = start;

  while (current != null && !stop(current)) {
    matches.push(...findJupyterNotebookContents(current));
    current = direction === "next" ? current.nextElementSibling : current.previousElementSibling;
  }

  return matches;
}

function getNextAttachmentDivs(button: Element | null): Element[] {
  const attachments: Element[] = [];
  let current = button?.nextElementSibling ?? null;

  while (current != null) {
    if (current.classList.contains("attachmentDiv")) {
      attachments.push(current);
    }
    current = current.nextElementSibling;
  }

  return attachments;
}

function parseAttachmentsFromTextField(fieldId: string | null): Element[] {
  const fragment = DOMPurify.sanitize(getTextFieldHtml(fieldId), { RETURN_DOM_FRAGMENT: true });

  return [...fragment.querySelectorAll(".attachmentDiv")];
}

function getAttachmentRecordId(attachment: Element, isNotebook: boolean): string | null {
  if (isNotebook) {
    const downloadLink = attachment.querySelector<HTMLAnchorElement>(".inlineActionLink.downloadActionLink");

    return downloadLink?.getAttribute("href")?.substring(12) ?? null;
  }

  const attachmentInfo = attachment.querySelector<HTMLElement>(".attachmentInfoDiv");

  return attachmentInfo?.id.substring(18) ?? null;
}

function isHidden(element: HTMLElement): boolean {
  return Boolean(element.hidden) || window.getComputedStyle(element).display === "none";
}

function errorMessage(): HTMLElement {
  const message = document.createElement("p");
  message.setAttribute("role", "alert");
  message.textContent = i18n.t("workspace:jupyterNotebooks.loadError");
  return message;
}

/**
 * Records each wrapper's notebook attachments and shows its button. Nothing is
 * fetched or rendered until the viewer is opened.
 * Notebook pages and structured doc pages find attachments differently.
 */
function discoverNotebooks(isForNotebookPage = false) {
  for (const wrapperDiv of document.getElementsByClassName("jupyter_notebooks_contents")) {
    const state = wrappers.get(wrapperDiv);
    if (state != null && state.status !== "idle") {
      continue;
    }
    const fileIds = getAttachedFilesByParsingEmbeddedText(isForNotebookPage, wrapperDiv.getAttribute("data-field-id"));
    if (state == null) {
      wrappers.set(wrapperDiv, { fileIds, status: "idle", disposed: false, roots: [] });
    } else {
      state.fileIds = fileIds;
    }
  }
}

function disposeDetachedWrappers() {
  for (const [wrapperDiv, state] of wrappers) {
    if (!wrapperDiv.isConnected) {
      state.disposed = true;
      for (const root of state.roots) {
        root.unmount();
      }
      state.roots = [];
      wrappers.delete(wrapperDiv);
    }
  }
}

async function loadNotebooks(wrapperDiv: HTMLElement, state: WrapperState) {
  state.status = "loading";
  // The live region sits beside the busy container, not inside it, so the loading text is announced.
  const status = document.createElement("div");
  status.setAttribute("role", "status");
  const content = document.createElement("div");
  content.setAttribute("aria-busy", "true");
  wrapperDiv.append(status, content);
  try {
    await fillContent(wrapperDiv, state, status, content);
  } finally {
    content.removeAttribute("aria-busy");
  }
}

async function fillContent(wrapperDiv: HTMLElement, state: WrapperState, status: HTMLElement, content: HTMLElement) {
  const isOwned = () => !state.disposed && wrapperDiv.isConnected;

  let viewer: typeof import("./JupyterNotebookViewer");
  try {
    await i18n.loadNamespaces("workspace");
    if (!isOwned()) {
      return;
    }
    status.textContent = i18n.t("workspace:jupyterNotebooks.loading");
    viewer = await import("./JupyterNotebookViewer");
  } catch (error) {
    if (!isOwned()) {
      return;
    }
    console.warn("Failed to load the Jupyter notebook viewer", error);
    status.replaceWith(errorMessage());
    content.remove();
    state.status = "idle";
    return;
  }
  if (!isOwned()) {
    return;
  }

  await Promise.allSettled(
    state.fileIds.map(async (fileId) => {
      const rootDiv = document.createElement("div");
      rootDiv.id = `rootDiv_${fileId}`;
      content.append(rootDiv);
      try {
        const notebook = await viewer.fetchNotebook(fileId);
        if (isOwned() && rootDiv.isConnected) {
          state.roots.push(viewer.renderNotebook(rootDiv, notebook, fileId));
        }
      } catch (error) {
        console.warn(`Failed to load Jupyter notebook ${fileId}`, error);
        if (isOwned()) {
          rootDiv.append(errorMessage());
        }
      }
    }),
  );
  if (!state.disposed) {
    status.remove();
    state.status = "loaded";
  }
}

function onViewerClick(event: Event) {
  const { detail } = event as CustomEvent<{ id: string | number }>;

  for (const wrapperDiv of [...document.getElementsByClassName("jupyter_notebooks_contents")]) {
    if (!(wrapperDiv instanceof HTMLElement) || wrapperDiv.getAttribute("data-field-id") !== `${detail.id}`) {
      continue;
    }
    toggleElement(wrapperDiv);
    const state = wrappers.get(wrapperDiv);
    if (state?.status === "idle" && state.fileIds.length > 0 && !isHidden(wrapperDiv)) {
      for (const alert of wrapperDiv.querySelectorAll(":scope > [role='alert']")) {
        alert.remove();
      }
      void loadNotebooks(wrapperDiv, state);
    }
  }
}

function onNotebookEntryLoaded() {
  disposeDetachedWrappers();
  discoverNotebooks(true);
}

function installJupyterNotebookListeners(): () => void {
  // dispatched by journal.js each time a notebook entry is (re)loaded
  window.addEventListener("jupyterNotebooks-init", onNotebookEntryLoaded);
  window.addEventListener("jupyter_viewer_click", onViewerClick);
  return () => {
    window.removeEventListener("jupyterNotebooks-init", onNotebookEntryLoaded);
    window.removeEventListener("jupyter_viewer_click", onViewerClick);
  };
}

export const uninstallJupyterNotebookListeners = installJupyterNotebookListeners();

// structured document pages; notebook pages rely on the jupyterNotebooks-init event
discoverNotebooks();

function thereAreNoOtherJupyterDivsBetweenThisAndTheAttachmentDiv(fieldId: string | null) {
  const button = getFieldButton(fieldId);
  const matches = getJupyterDivsUntil(
    button?.nextElementSibling ?? null,
    (element) => element.classList.contains("attachmentDiv"),
    "next",
  );

  for (const jupyterDiv of matches) {
    const matchedID = jupyterDiv.getAttribute("data-field-id");
    if (fieldId !== matchedID) {
      return false;
    }
  }

  return true;
}

function thereAreNoOtherJupyterDivsBetweenTheAttachmentDivAndThis(attachment: Element, fieldId: string | null) {
  const buttonId = `jupyter_notebooks_button_${fieldId}`;
  const matches = getJupyterDivsUntil(
    attachment.previousElementSibling,
    (element) => element.id === buttonId,
    "previous",
  );

  for (const jupyterDiv of matches) {
    const matchedID = jupyterDiv.getAttribute("data-field-id");
    if (fieldId !== matchedID) {
      return false;
    }
  }

  return true;
}

/*
 * we are only interested in embedded jupyter links
 */
function getTextFieldHtml(fieldId: string | null): string {
  if (fieldId == null) {
    return "";
  }

  const textField = document.getElementById(`rtf_${fieldId}`);

  if (
    textField instanceof HTMLInputElement ||
    textField instanceof HTMLTextAreaElement ||
    textField instanceof HTMLSelectElement
  ) {
    return textField.value;
  }

  return "";
}

function getAttachedFilesByParsingEmbeddedText(isNotebook: boolean, fieldId: string | null): string[] {
  const recordIds: string[] = [];
  //For documents in any mode and notebook entries in 'edit' mode, this will create an array of all attachments in this textfield
  //However, for notebooks in 'view' mode this will create an array of all attachments in the entire document
  const attachments = isNotebook
    ? getNextAttachmentDivs(getFieldButton(fieldId))
    : parseAttachmentsFromTextField(fieldId);

  if (attachments.length > 0) {
    for (const attachment of attachments) {
      const record = getAttachmentRecordId(attachment, isNotebook);
      const html = attachment.innerHTML;

      if (!record || typeof html !== "string") {
        continue;
      }

      if (html.includes("ipynb")) {
        // In Notebook 'view mode', attachment divs have no connection to a useable ID for finding them
        // So we determine if our jupyter div has no other jupyter divs between it and the next attachment div
        if (thereAreNoOtherJupyterDivsBetweenThisAndTheAttachmentDiv(fieldId)) {
          const button = getFieldButton(fieldId);

          if (button != null) {
            showElement(button, "inline-block");
          }
          if (thereAreNoOtherJupyterDivsBetweenTheAttachmentDivAndThis(attachment, fieldId)) {
            recordIds.push(record);
          }
        }
      }
    }
  }
  return recordIds;
}
