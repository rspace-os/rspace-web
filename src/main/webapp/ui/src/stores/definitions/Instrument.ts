import type { Field } from "./Field";
import type { HasLocation } from "./HasLocation";
import type { FullImage, InventoryRecord } from "./InventoryRecord";

export interface Instrument extends InventoryRecord, HasLocation {
  fields: Array<Field>;
  withFullImage<T>(fn: (image: FullImage) => Promise<T>): Promise<T>;
}
