import type { VariantProps } from "class-variance-authority";
import type { ReactNode } from "react";
import type { alertToneVariants } from "@/modules/common/ui/alert";

/** A one-line result of a table action, shown above the table until the user dismisses it. */
export type TableListAlert = {
  /** Pushing an alert with an existing id replaces it. */
  id: string;
  message: ReactNode;
  actions?: ReactNode;
  tone?: NonNullable<VariantProps<typeof alertToneVariants>["variant"]>;
  icon?: ReactNode;
  undo?: {
    label?: string;
    run: () => Promise<unknown> | unknown;
    /** The row to focus once the undo lands, such as a row the undo brings back. */
    focusRowId?: string;
    /** Replaces the alert's message when the undo fails. */
    describeError?: (error: unknown) => string;
  };
};

export type TableListAlertsApi = {
  push: (...alerts: TableListAlert[]) => void;
  dismiss: (id: string) => void;
};

export type AlertEntry = TableListAlert & {
  /** Unique per push, so a replacement mounts a new item. */
  renderKey: number;
  status: "idle" | "undoing" | "failed";
  failure?: string;
  /** Whether the attached table has committed this entry; the newest unpresented entry may take focus. */
  presented: boolean;
};
