import { createRoot, type Root } from "react-dom/client";
import ExternalWorkflowInvocations from "@/eln/eln-external-workflows/ExternalWorkflowInvocations";
import I18nRoot from "@/modules/common/i18n/I18nRoot";

const externalWorkflowRoots = new WeakMap<Element, Root>();

function getExternalWorkflowRoot(container: Element): Root {
  const existingRoot = externalWorkflowRoots.get(container);
  if (existingRoot) {
    return existingRoot;
  }

  const root = createRoot(container);
  externalWorkflowRoots.set(container, root);
  return root;
}

/**
 * Notebook pages and structured document pages need different positioning for the Workflow button.
 */
export function mountExternalWorkflows(wrapperDivs: Iterable<HTMLElement>, isForNotebookPage: boolean): void {
  for (const wrapperDiv of wrapperDivs) {
    // Showing another notebook entry while the module loaded replaces the markup that was scanned.
    if (!wrapperDiv.isConnected) continue;
    const fieldId = wrapperDiv.getAttribute("data-field-id");
    if (isForNotebookPage) {
      wrapperDiv.style.position = "relative";
    }
    getExternalWorkflowRoot(wrapperDiv).render(
      <I18nRoot namespaces={["apps"]}>
        <ExternalWorkflowInvocations isForNotebookPage={isForNotebookPage} fieldId={fieldId} />
      </I18nRoot>,
    );
  }
}
