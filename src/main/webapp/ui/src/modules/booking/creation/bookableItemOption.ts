import { pick } from "es-toolkit";
import { schedulingSettingsFieldNames } from "@/modules/booking/configuration/schedulingSettingsSchema";
import { hasKeys } from "@/modules/booking/domain/availability";
import type { BookingCatalogueItemDocument } from "@/modules/common/api/v2/generated/models/bookingCatalogueItemDocument";
import type { BookingConfigurationCapabilities } from "@/modules/common/api/v2/generated/models/bookingConfigurationCapabilities";

export type BookableItemOption = Required<
  Pick<
    BookingCatalogueItemDocument,
    | "configurationId"
    | "targetId"
    | "globalId"
    | "name"
    | "timezone"
    | "slotGranularityMinutes"
    | "incrementUnit"
    | "openingHours"
    | "bufferBeforeMinutes"
    | "bufferAfterMinutes"
    | "maxBookingDurationMinutes"
    | "allowDoubleBooking"
  >
> & {
  capabilities?: Pick<BookingConfigurationCapabilities, "canCreateBlockout"> &
    Partial<Pick<BookingConfigurationCapabilities, "canCreateBooking" | "canEditConfiguration">>;
};

const POLICY_KEYS = ["timezone", ...schedulingSettingsFieldNames] as const;

type CompleteBookableItemOptionSource = Omit<
  BookableItemOption,
  "configurationId" | "targetId" | "globalId" | "name"
> & {
  id: number;
  target: {
    globalId: string;
    value: { id: number; name: string };
  };
};

type BookableItemOptionSource = {
  id: number;
  target?: CompleteBookableItemOptionSource["target"] | null;
} & Partial<Omit<BookableItemOption, "configurationId" | "targetId" | "globalId" | "name">>;

export function bookableItemOption(source: CompleteBookableItemOptionSource): BookableItemOption;
export function bookableItemOption(source: BookableItemOptionSource): BookableItemOption | null;
export function bookableItemOption(source: BookableItemOptionSource): BookableItemOption | null {
  if (!hasKeys(source, POLICY_KEYS) || !source.target) return null;
  return {
    configurationId: source.id,
    targetId: source.target.value.id,
    globalId: source.target.globalId,
    name: source.target.value.name,
    ...pick(source, POLICY_KEYS),
    capabilities: source.capabilities,
  };
}
