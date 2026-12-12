import type { ReactNode } from "react";
import { type Container, createRoot as createReactRoot, type Root, type RootOptions } from "react-dom/client";
import { MuiCssLayerProvider } from "../MuiCssLayerProvider";

function ownerDocumentFor(container: Container): Document {
  const node = container as Node;
  if (node.nodeType === Node.DOCUMENT_NODE) {
    return node as Document;
  }
  if (node.ownerDocument) {
    return node.ownerDocument;
  }
  throw new Error("Ketcher's React root requires an owner document.");
}

export function withKetcherEmotionCache(root: Root, container: Container): Root {
  const ownerDocument = ownerDocumentFor(container);
  return {
    render(children: ReactNode) {
      root.render(<MuiCssLayerProvider container={ownerDocument}>{children}</MuiCssLayerProvider>);
    },
    unmount() {
      root.unmount();
    },
  };
}

export function createRoot(container: Container, options?: RootOptions): Root {
  return withKetcherEmotionCache(createReactRoot(container, options), container);
}
