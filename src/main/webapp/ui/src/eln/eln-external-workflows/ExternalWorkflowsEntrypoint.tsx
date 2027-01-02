/**
 * ExternalWorkflows (eg Galaxy) represents remote computation. RSpace will display a data table
 * of external workflows that have used data attached to an RSpace Document and subsequently uploaded to a remote server
 * then used in remote computation.
 *
 * The mount points only exist when Galaxy is enabled, so the UI and its data grid are fetched only when one is found.
 */
function loadExternalWorkflowsUI(isForNotebookPage = false): Promise<void> {
  const wrapperDivs = Array.from(document.querySelectorAll<HTMLElement>(".ext-workflows-textfield"));
  if (wrapperDivs.length === 0) {
    return Promise.resolve();
  }
  return import("./mountExternalWorkflows")
    .then(({ mountExternalWorkflows }) => mountExternalWorkflows(wrapperDivs, isForNotebookPage))
    .catch((error: unknown) => {
      console.error("Failed to load the external workflows UI", error);
    });
}

/**
 * Dispatched by journal.js each time a notebook entry is shown.
 */
window.addEventListener("extWorkFlows-init", () => {
  void loadExternalWorkflowsUI(true);
});

void loadExternalWorkflowsUI();
