import type { BarcodeRecord } from "../../../../stores/definitions/Barcode";

/* mocking barcode objects */

export const persistedBarcode1: BarcodeRecord = {
  data: "50404957",
  description: "Scanned EAN-8: 50404957",
  imageUrl: null,
  paramsForBackend: {},
  isDeleted: false,
  isDeletable: true,
  deletedCopy: () => null,
  descriptionIsEditable: true,
  setDescription: () => undefined,
  fetchImage: () => Promise.resolve(new File([], "", { type: "image/png" })),
  renderedDescription: <></>,
};
