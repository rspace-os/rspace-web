import Skeleton from "@mui/material/Skeleton";
import { createRoot, type Root } from "react-dom/client";
import { onDomReady } from "@/util/domReady";
import I18nRoot from "../../modules/common/i18n/I18nRoot";
import { toolbarReady } from "../toolbarReady";
import type { ToolbarUpdate } from "../types";
import NotebookToolbar, { type NotebookToolbarProps } from "./Toolbar";

// CreateMenu renders NewFolder and NewNotebook, which use the workspace namespace.
const NAMESPACES = ["workspace", "common"] as const;

let rootNode: Root | null = null;
let domContainer: HTMLElement | null = null;

/*
 * We remember the last props so that renderToolbar only needs to be passed the
 * props that have changed
 */
let prevProps: Omit<NotebookToolbarProps, "domContainer"> = {
  conditionalRender: {
    print: true,
    export: true,
  },
  eventHandlers: {
    onCreateRequest: () => {},
    onExportDocument: () => {},
  },
};

window.renderToolbar = (newProps?: ToolbarUpdate) => {
  if (!rootNode || !domContainer) {
    const container = document.getElementById("toolbar2");
    if (!container) {
      throw new Error("Required notebook toolbar mount container #toolbar2 was not found.");
    }
    domContainer = container;
    rootNode = createRoot(container);
  }
  prevProps = {
    conditionalRender: {
      ...prevProps.conditionalRender,
      ...(newProps?.conditionalRender ?? {}),
    },
    eventHandlers: {
      ...prevProps.eventHandlers,
      ...(newProps?.eventHandlers ?? {}),
    },
  };
  rootNode.render(
    // content() uses i18n.t() directly, not the hook, so I18nRoot must gate this whole render or labels freeze as raw keys.
    <I18nRoot namespaces={NAMESPACES} fallback={<Skeleton variant="rectangular" height={64} />}>
      <NotebookToolbar domContainer={domContainer} {...prevProps} />
    </I18nRoot>,
  );
};

/*
 * Mounting at DOM ready, after the jQuery ready handlers have registered their
 * ReactToolbarMounted listeners (see domReady), rather than waiting for every
 * image to load.
 */
onDomReady(() => {
  window.renderToolbar();
}, toolbarReady(NAMESPACES));
