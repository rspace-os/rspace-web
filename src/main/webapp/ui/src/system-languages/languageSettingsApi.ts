import { ApiV2Error, ApiV2UnexpectedResponseError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  type getAdminLanguageSettings,
  getGetAdminLanguageSettingsSuspenseQueryOptions,
  patchAdminLanguageSettings,
} from "@/modules/common/api/v2/generated/admin/admin";
import type { AdminLanguageSettings } from "@/modules/common/api/v2/generated/models/adminLanguageSettings";
import type { AdminLanguageSettingsPatch } from "@/modules/common/api/v2/generated/models/adminLanguageSettingsPatch";
import { ApiV2IdentityChangedError } from "@/modules/common/api/v2/tokenProvider";
import { retryUnlessClientError } from "@/modules/common/queries/queryRetry";

export type LanguageSettings = AdminLanguageSettings & { etag: string };

/** What the section edits: every member of the PATCH body, all present. */
export type LanguageSettingsDraft = Required<{
  [Key in keyof AdminLanguageSettingsPatch]: NonNullable<AdminLanguageSettingsPatch[Key]>;
}>;

type LanguageSettingsResponse = Awaited<ReturnType<typeof getAdminLanguageSettings>>;

function withEtag(response: LanguageSettingsResponse): LanguageSettings {
  const etag = response.headers.get("ETag");
  if (!etag) throw new ApiV2UnexpectedResponseError("invalidBody");
  return { ...response.body, etag };
}

/**
 * Never stale, so the settings are fetched once and refetched only on Reload: the ETag cannot change under an
 * unsaved draft, and a save sends the version the draft started from.
 */
export function languageSettingsQuery() {
  return getGetAdminLanguageSettingsSuspenseQueryOptions<LanguageSettings>({
    query: { select: withEtag, retry: retryUnlessClientError, staleTime: Number.POSITIVE_INFINITY },
  });
}

/** Saves the draft against the version it was made from, so a concurrent change answers 412. */
export async function saveLanguageSettings(
  draft: LanguageSettingsDraft,
  expectedEtag: string,
): Promise<{ response: LanguageSettingsResponse; settings: LanguageSettings }> {
  const response = await patchAdminLanguageSettings(draft, { "If-Match": expectedEtag });
  return { response, settings: withEtag(response) };
}

/** API v2 failures carry translated messages; anything else gets a generic one. */
export function failureMessage(error: Error, genericMessage: string): string {
  if (error instanceof ApiV2Error || error instanceof ApiV2IdentityChangedError) return error.message;
  return genericMessage;
}
