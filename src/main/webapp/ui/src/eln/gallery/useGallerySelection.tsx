import { action, computed, makeObservable, observable } from "mobx";
import React from "react";
import i18n from "@/modules/common/i18n";
import RsSet from "../../util/set";
import type { GalleryFile } from "./useGalleryListing";

/*
 * We use a Map even though the interface exposed by this module is more akin
 * to a Set because we want to be able to check the inclusion of files based on
 * their key. There are various points in the UI where the particular objects in
 * memory that are modelling the Gallery Files are replaced, and so we must
 * compare based on their keys to make sure we don't end up with the same file
 * added to the Selection twice. We use keys rather than ids because remote
 * files do not always have ids, sometimes a path is all we have. We can't use
 * RsSet, even though it has `hasWithEq` that would suffice, because it is not
 * observable.
 */
class Selection {
  /*
   * Mobx does not support ECMA private fields, so we are forced to expose this
   * property. NOBODY outside of this module should fiddle with this Map.
   */
  _state: Map<GalleryFile["key"], GalleryFile>;

  private onlyAllowSingleSelection: boolean;

  constructor({ onlyAllowSingleSelection = false }: { onlyAllowSingleSelection?: boolean } = {}) {
    makeObservable(this, {
      _state: observable,
      isEmpty: computed,
      size: computed,
      label: computed,
      clear: action,
      append: action,
      remove: action,
    });
    this._state = new Map<GalleryFile["key"], GalleryFile>();
    this.onlyAllowSingleSelection = onlyAllowSingleSelection;
  }

  get isEmpty(): boolean {
    return this._state.size === 0;
  }

  get size(): number {
    if (this.onlyAllowSingleSelection) return 1;
    return this._state.size;
  }

  clear() {
    this._state.clear();
  }

  append(file: GalleryFile) {
    if (this.onlyAllowSingleSelection) this.clear();
    this._state.set(file.key, file);
  }

  remove(file: GalleryFile) {
    this._state.delete(file.key);
  }

  includes(file: GalleryFile): boolean {
    return this._state.has(file.key);
  }

  asSet(): RsSet<GalleryFile> {
    return new RsSet(this._state.values());
  }

  get label(): string {
    if (this.isEmpty) return i18n.t("gallery:selection.empty");
    const folderCount = this.asSet().filter((f) => f.isFolder).size;
    const fileCount = this.size - folderCount;
    if (fileCount > 0 && folderCount > 0) {
      return i18n.t("gallery:selection.filesAndFolders", { fileCount, folderCount });
    }
    if (fileCount > 0) return i18n.t("gallery:selection.files", { count: fileCount });
    return i18n.t("gallery:selection.folders", { count: folderCount });
  }
}

const DEFAULT_SELECTION_CONTEXT: Selection = new Selection();

const SelectionContext: React.Context<Selection> = React.createContext(DEFAULT_SELECTION_CONTEXT);

/**
 * A provider component for scoping the selection of the GalleryFiles to a
 * section of the UI.
 *
 * The selection is created once, when the provider mounts, so that it
 * survives re-renders of the component that renders the provider. As a
 * result, `onlyAllowSingleSelection` is read only on mount; to change it,
 * remount the provider (for example with a `key`).
 */
export const GallerySelection = ({
  children,
  onlyAllowSingleSelection,
}: {
  children: React.ReactNode;
  onlyAllowSingleSelection?: boolean;
}): React.ReactNode => {
  const [selection] = React.useState(() => new Selection({ onlyAllowSingleSelection }));
  return <SelectionContext.Provider value={selection}>{children}</SelectionContext.Provider>;
};

/**
 * Hook for getting the nearest Selection.
 */
export function useGallerySelection(): Selection {
  return React.useContext(SelectionContext);
}

/**
 * Clears the nearest Selection whenever `open` is false. For dialogs that stay
 * mounted between uses, so that each use starts with nothing selected.
 */
export function useClearSelectionWhenClosed(open: boolean): void {
  const selection = useGallerySelection();
  React.useEffect(() => {
    if (!open) selection.clear();
  }, [open, selection]);
}
