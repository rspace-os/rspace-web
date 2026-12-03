import { queryOptions, useQuery } from "@tanstack/react-query";
import { useRef } from "react";
import { ApiV2Error, ApiV2SessionEndedError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ErrorType } from "@/modules/common/api/v2/apiV2Fetch";
import {
  getListFeatureFlagsQueryKey,
  listFeatureFlags,
} from "@/modules/common/api/v2/generated/feature-flags/feature-flags";
import type { FeatureFlagsRead } from "@/modules/common/api/v2/generated/models/featureFlagsRead";
import type { FeatureFlagName } from "./generatedFeatureFlags";
import { disabledFeatureFlags, type FeatureFlagResponse, featureFlagsFromDocuments } from "./schema";

export async function getFeatureFlags(): Promise<FeatureFlagResponse> {
  const documents: FeatureFlagsRead[] = [];
  let page = 1;
  while (true) {
    const result = await listFeatureFlags({ limit: 100, page });
    documents.push(...result.docs);
    if (!result.hasNextPage) break;
    if (result.page !== page) throw new Error("Feature flag pagination did not advance");
    page = result.page + 1;
  }
  return featureFlagsFromDocuments(documents);
}

export const featureFlagsQueryOptions = () =>
  queryOptions<FeatureFlagResponse, ErrorType<unknown>>({
    queryKey: [...getListFeatureFlagsQueryKey({ limit: 100 }), "featureFlags"],
    queryFn: getFeatureFlags,
    staleTime: Infinity,
    gcTime: Infinity,
    retry: retryFeatureFlagRead,
  });

export function useFeatureFlags() {
  return useQuery({ ...featureFlagsQueryOptions(), placeholderData: disabledFeatureFlags });
}

/** Retries twice, but never a 4xx answer or an ended session (whose status may be the login page's 200). */
export function retryFeatureFlagRead(failureCount: number, error: unknown): boolean {
  if (error instanceof ApiV2SessionEndedError) return false;
  const status = error instanceof ApiV2Error ? error.status : undefined;
  return !(status !== undefined && status >= 400 && status < 500) && failureCount < 2;
}

export function useIsFeatureFlagEnabled(flagName: FeatureFlagName): boolean {
  const featureFlags = useFeatureFlags();
  // Keep app gating stable until an explicit page reload.
  const frozen = useRef<boolean | undefined>(undefined);
  if (frozen.current === undefined && !featureFlags.isPlaceholderData) {
    frozen.current = featureFlags.data?.flags[flagName]?.value ?? false;
  }
  return frozen.current ?? false;
}
