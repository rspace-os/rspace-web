export interface ApiInventoryQuantity {
  numericValue: number;
  unitId: number;
}

export type ApiInventoryResultType = "CONTAINER" | "SAMPLE" | "SUBSAMPLE" | "INSTRUMENT" | "INSTRUMENT_TEMPLATE";

export interface ApiInventoryExtraField {
  name: string;
  content: string | null;
  link?: { relationType: string; targetGlobalId: string } | null;
}

export interface ApiInventoryRecordInfo {
  id: number;
  globalId: string;
  name: string;
  quantity?: ApiInventoryQuantity;
  extraFields?: ApiInventoryExtraField[];
}
