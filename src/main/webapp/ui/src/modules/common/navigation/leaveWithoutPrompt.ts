let suppressed = false;

/**
 * Runs a full-page navigation that must not ask about unsaved changes, such as leaving an ended session or reloading
 * for another identity. The page is being replaced, so the browser's leave prompt stays off from here on.
 */
export function leaveWithoutPrompt(leave: () => void) {
  suppressed = true;
  leave();
}

export const unloadPromptSuppressed = () => suppressed;
