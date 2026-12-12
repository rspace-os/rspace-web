import Box from "@mui/material/Box";
import { render } from "@testing-library/react";
import type { ReactNode } from "react";
import type { Root } from "react-dom/client";
import { expect, test, vi } from "vitest";
import { withKetcherEmotionCache } from "../KetcherEmotionRoot";

const KETCHER_CONTROLS = "Ketcher controls";

test("adds the request nonce to styles from Ketcher's internal React root", () => {
  const targetDocument = document.implementation.createHTMLDocument();
  const nonceMeta = targetDocument.createElement("meta");
  nonceMeta.setAttribute("property", "csp-nonce");
  nonceMeta.nonce = "ketcher-nonce";
  targetDocument.head.appendChild(nonceMeta);

  let wrappedChildren: ReactNode = null;
  const innerRoot: Root = {
    render(children) {
      wrappedChildren = children;
    },
    unmount: vi.fn(),
  };
  const ketcherRoot = withKetcherEmotionCache(innerRoot, targetDocument.body);
  ketcherRoot.render(<Box sx={{ color: "tomato" }}>{KETCHER_CONTROLS}</Box>);

  render(wrappedChildren, { container: targetDocument.body });

  expect(targetDocument.body.textContent).toContain(KETCHER_CONTROLS);
  /* eslint-disable testing-library/no-node-access -- CSP behavior requires checking Emotion's generated style tag. */
  const styleTags = Array.from(targetDocument.head.querySelectorAll<HTMLStyleElement>("style[data-emotion]"));
  /* eslint-enable testing-library/no-node-access */
  expect(styleTags.length).toBeGreaterThan(0);
  expect(styleTags.every((styleTag) => styleTag.nonce === "ketcher-nonce")).toBe(true);
});
