import { type CSSObject, keyframes, lighten } from "@mui/material/styles";
import { SELECTED_OR_FOCUS_BLUE } from "./common";

/**
 * The border that marks a folder as somewhere the file being dragged can be
 * dropped. It is static: an infinite animation on every candidate folder cost
 * the main thread work on each frame for as long as a drag was held.
 */
export const DROP_TARGET_HINT_BORDER = `2px solid ${lighten(SELECTED_OR_FOCUS_BLUE, 0.6)}`;

const dropTargetPulse = keyframes`
  0%, 100% { opacity: 1; }
  50% { opacity: 0; }
`;

/**
 * The drag cancel button's hint: the same border, pulsing towards a lighter
 * blue unless the user prefers reduced motion. The pulse fades an overlay's
 * `opacity` rather than animating `border-color`, so it runs on the compositor.
 */
export const PULSING_DROP_TARGET_HINT: CSSObject = {
  position: "relative",
  border: `2px solid ${lighten(SELECTED_OR_FOCUS_BLUE, 0.8)}`,
  "&::after": {
    content: '""',
    position: "absolute",
    inset: "-2px",
    border: DROP_TARGET_HINT_BORDER,
    borderRadius: "inherit",
    pointerEvents: "none",
    "@media (prefers-reduced-motion: no-preference)": {
      animation: `${dropTargetPulse} 2s linear infinite`,
    },
  },
};
