import type { TableListPresentationVisibility } from "../types";

export type BodyState = "loading" | "error" | "empty" | "rows";

export function presentationClass(visibility: Exclude<TableListPresentationVisibility, false>): string | undefined {
  if (visibility === "narrow") return "@3xl/table-list:hidden";
  if (visibility === "wide") return "hidden @3xl/table-list:block";
  return undefined;
}
