import useUiPreference, { PREFERENCES } from "../../../hooks/api/useUiPreference";
import type { GallerySection } from "../common";

/**
 * The picker's selected section. Without a single section the picker opens where the user last
 * left it and remembers each change; with one, it stays there and leaves that preference alone, so
 * a caller limited to one section does not move every other picker.
 */
export default function usePickerSection(
  onlySection?: GallerySection,
): [GallerySection, (section: GallerySection) => void] {
  const remembered = useUiPreference<GallerySection>(PREFERENCES.GALLERY_PICKER_INITIAL_SECTION, {
    defaultValue: "Chemistry",
  });
  return onlySection ? [onlySection, () => {}] : remembered;
}
