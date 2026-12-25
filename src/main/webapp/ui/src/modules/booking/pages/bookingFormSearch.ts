import { isPlainDate } from "@/modules/booking/domain/bookingTime";
import { normaliseInstrumentGlobalId } from "@/modules/booking/domain/instrumentGlobalId";

export function bookingFormSearch(search: Record<string, unknown>): { date?: string; target?: string } {
  const target = typeof search.target === "string" ? normaliseInstrumentGlobalId(search.target) : null;
  return {
    date: typeof search.date === "string" && isPlainDate(search.date) ? search.date : undefined,
    ...(target === null ? {} : { target }),
  };
}
