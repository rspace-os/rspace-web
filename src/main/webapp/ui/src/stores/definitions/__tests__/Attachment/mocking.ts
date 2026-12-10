/*
 */

import type { Attachment } from "../../Attachment";
import type { GlobalId } from "../../BaseRecord";

export const mockAttachment = ({
  setImageLink,
  createImageUrl,
}: {
  setImageLink?: () => Promise<void>;
  createImageUrl?: () => Promise<string>;
}): Attachment => {
  return {
    id: 1,
    name: "",
    globalId: "IF1",
    iconName: "",
    recordTypeLabel: "",
    owner: null,
    deleted: false,
    cardTypeLabel: "",
    permalinkURL: null,
    recordDetails: {},
    imageLink: null,
    loadingImage: false,
    loadingString: false,
    chemicalString: "",
    removed: false,
    getFile: () => Promise.reject<File>(new Error("Not implemented")),
    remove: () => {},
    download: () => Promise.resolve(),
    createChemicalPreview: () => Promise.resolve(),
    revokeChemicalPreview: () => {},
    setImageLink: setImageLink ?? (() => Promise.resolve()),
    createImageUrl: createImageUrl ?? (() => Promise.reject<string>(new Error("Not implemented"))),
    revokeAuthenticatedLink: () => {},
    isChemicalFile: true,
    chemistrySupported: true,
    previewSupported: true,
    save: (_parentGlobalId: GlobalId) => Promise.resolve(),
  };
};
