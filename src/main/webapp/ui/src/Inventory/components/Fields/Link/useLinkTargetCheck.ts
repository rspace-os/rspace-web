import { useRef, useState } from "react";
import { checkLinkTargetExists } from "./linkTargetExists";

export type LinkTargetCheckResult = "exists" | "missing" | "superseded";

/**
 * Runs {@link checkLinkTargetExists} for a link editor's Apply, and lets a later Cancel, Discard or
 * staged edit supersede a check that is still pending. A superseded check resolves to
 * "superseded", so the editor commits nothing (RSDEV-1902, RSDEV-1905).
 */
export default function useLinkTargetCheck(): {
  checking: boolean;
  check: (globalId: string) => Promise<LinkTargetCheckResult>;
  supersede: () => void;
} {
  const [checking, setChecking] = useState(false);
  // A ref, not state: the pending check reads the latest value after its await.
  const latestCheck = useRef(0);

  const check = async (globalId: string): Promise<LinkTargetCheckResult> => {
    latestCheck.current += 1;
    const thisCheck = latestCheck.current;
    setChecking(true);
    const exists = await checkLinkTargetExists(globalId);
    if (thisCheck !== latestCheck.current) return "superseded";
    setChecking(false);
    return exists ? "exists" : "missing";
  };

  const supersede = (): void => {
    latestCheck.current += 1;
    setChecking(false);
  };

  return { checking, check, supersede };
}
