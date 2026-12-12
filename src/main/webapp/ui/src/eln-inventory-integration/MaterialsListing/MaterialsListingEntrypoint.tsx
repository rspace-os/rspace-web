import { getIslandRoot, unmountDetachedIslands } from "@/util/islandRoots";
import Analytics from "../../Inventory/Analytics";
import I18nRoot from "../../modules/common/i18n/I18nRoot";
import { FAB_SIZE, MaterialsListing, NewMaterialsListing } from "./MaterialsListing";

function initListOfMaterials({
  makeWrapperRelative,
  fabRightPadding,
}: {
  makeWrapperRelative: boolean;
  fabRightPadding: number;
}) {
  const globalWindow = window as Window & {
    canBeEditable?: () => boolean;
    isEditable?: boolean;
  };
  let canEdit: boolean | null = null;

  if (typeof globalWindow.canBeEditable === "function") {
    canEdit = globalWindow.canBeEditable();
  } else if (typeof globalWindow.isEditable === "boolean") {
    canEdit = globalWindow.isEditable;
  }

  Array.from(document.getElementsByClassName("invMaterialsListing")).forEach((wrapperDiv) => {
    const listingWrapper = wrapperDiv as HTMLDivElement;
    const { fieldId, documentId } = listingWrapper.dataset;

    if (!fieldId) return;

    const root = getIslandRoot(listingWrapper);
    root.render(
      <I18nRoot namespaces={["inventory", "common"]}>
        <Analytics>
          <MaterialsListing elnFieldId={fieldId} canEdit={canEdit} fabRightPadding={fabRightPadding} />
        </Analytics>
      </I18nRoot>,
    );
    if (makeWrapperRelative) listingWrapper.style.position = "relative";

    if (!documentId) return;

    const newButtonWrapper = document.querySelector(
      `.invMaterialsListing_new[data-field-id="${fieldId}"][data-document-id="${documentId}"]`,
    );
    if (newButtonWrapper) {
      getIslandRoot(newButtonWrapper).render(
        <I18nRoot namespaces={["inventory", "common"]}>
          <Analytics>
            <NewMaterialsListing elnFieldId={fieldId} />
          </Analytics>
        </I18nRoot>,
      );
    }
  });
}

/*
 * This is invoked on page load, for structuredDocument
 */
initListOfMaterials({
  makeWrapperRelative: false,
  fabRightPadding: -FAB_SIZE / 2,
});

/*
 * This is invoked by journal.js, when viewing via notebookEditor
 */
window.addEventListener("listOfMaterialInit", () => {
  // Release the previous entry's listings before mounting the new entry's.
  unmountDetachedIslands();
  initListOfMaterials({
    makeWrapperRelative: true,
    fabRightPadding: -FAB_SIZE,
  });
});
