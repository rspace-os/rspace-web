export type AppBarPage =
  | "workspace"
  | "gallery"
  | "inventory"
  | "system"
  | "myRSpace"
  | "aboutRSpace"
  | "booking"
  | "rspace";

import type { MakeRouteMatchUnion } from "@tanstack/react-router";
import type { ReactNode } from "react";

export type AppBarConfig = {
  currentPage: AppBarPage;
  /** false = auth-optional page: authenticated bar if logged in, else public bar. Default true = authenticated-only. */
  authenticated?: boolean;
  renderHamburger?: () => ReactNode;
  /** The account menu's Language entry. */
  languageMenu?: LanguageMenuSlot;
};

/** An account menu entry whose data loads ahead of the menu. */
export type LanguageMenuSlot = {
  /** Rendered in the bar once the signed-in person has loaded, so the entry is ready before the menu opens. */
  prefetch: ReactNode;
  /** Rendered in the open menu, before About RSpace. */
  content: ReactNode;
};

export type NavItem = {
  id: AppBarPage;
  label: string;
  href: string;
  routerTo?: MakeRouteMatchUnion["fullPath"];
  isVisible: boolean;
  description?: string;
  icon?: ReactNode;
  iconClassName?: string;
};
