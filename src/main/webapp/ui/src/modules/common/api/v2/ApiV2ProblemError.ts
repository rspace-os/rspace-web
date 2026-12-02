import i18n from "@/modules/common/i18n";
import type { ApiV2Problem } from "./generated/models/apiV2Problem";

/** Base class of every failure the API v2 transport and token provider normalise. */
export class ApiV2Error extends Error {
  readonly status?: number;

  constructor(message: string, options: { status?: number; cause?: unknown } = {}) {
    super(message, "cause" in options ? { cause: options.cause } : undefined);
    this.name = "ApiV2Error";
    this.status = options.status;
  }
}

export class ApiV2ProblemError extends ApiV2Error {
  declare readonly status: number;

  constructor(
    status: number,
    readonly code: string | undefined,
    message: string,
    readonly problem?: ApiV2Problem,
  ) {
    super(message, { status });
    this.name = "ApiV2ProblemError";
  }
}

/**
 * Whether `error` is a problem response matching every given criterion. A criterion given as a list matches any of
 * its values.
 */
export function isApiV2Problem(
  error: unknown,
  criteria: { status?: number | readonly number[]; code?: string | readonly string[] } = {},
): error is ApiV2ProblemError {
  if (!(error instanceof ApiV2ProblemError)) return false;
  const { status, code } = criteria;
  if (status !== undefined && !(typeof status === "number" ? [status] : status).includes(error.status)) return false;
  if (code === undefined) return true;
  return error.code !== undefined && (typeof code === "string" ? [code] : code).includes(error.code);
}

/**
 * Why a response could not be used:
 * - `undeclared`: the registry does not declare its status and media type;
 * - `invalidBody`: the body fails its schema (the Valibot error is the `cause`);
 * - `malformedJson`: the body is not JSON (the `SyntaxError` is the `cause`).
 */
export type ApiV2UnexpectedResponseReason = "undeclared" | "invalidBody" | "malformedJson";

/** The user-facing message for an HTTP failure without a problem body. */
export function httpStatusMessage(status: number): string {
  return i18n.t("common:apiErrors.apiV2.httpStatus", { status });
}

export class ApiV2UnexpectedResponseError extends ApiV2Error {
  readonly media?: string;

  constructor(
    readonly reason: ApiV2UnexpectedResponseReason,
    details: { status?: number; media?: string; cause?: unknown } = {},
  ) {
    const { media, ...options } = details;
    super(i18n.t("common:apiErrors.apiV2.unexpectedResponse"), options);
    this.name = "ApiV2UnexpectedResponseError";
    this.media = media;
  }
}

/** `fetch()` or reading a body failed while the request was not cancelled. */
export class ApiV2NetworkError extends ApiV2Error {
  constructor(cause: TypeError) {
    super(i18n.t("common:apiErrors.apiV2.network"), { cause });
    this.name = "ApiV2NetworkError";
  }
}

/**
 * The browser session has ended, so no token can be issued. `status` is the token route's 401 or 403, or 200 for the
 * HTML login page. Retrying cannot succeed, whatever the status.
 */
export class ApiV2SessionEndedError extends ApiV2Error {
  constructor(status: number | undefined, cause: unknown) {
    super(i18n.t("common:apiErrors.apiV2.sessionEnded"), { status, cause });
    this.name = "ApiV2SessionEndedError";
  }
}

/** The media type of a response, lower-cased and without parameters. */
export function responseMedia(response: Response): string {
  return response.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() ?? "";
}

/**
 * Whether `error` is a built-in error of this kind from any realm. `instanceof` would miss errors that `fetch()` raises
 * in another realm, such as Node's own fetch under Vitest's `vmForks` pool.
 */
function isBuiltInError<TName extends "SyntaxError" | "TypeError">(
  error: unknown,
  name: TName,
): error is TName extends "SyntaxError" ? SyntaxError : TypeError {
  return Object.prototype.toString.call(error) === "[object Error]" && (error as Error).name === name;
}

/**
 * Normalises a failure of `fetch()` or of reading a body. Cancellation passes through unchanged, whatever the signal's
 * reason, so TanStack Query still recognises it.
 */
export function transportFailure(error: unknown, signal?: AbortSignal | null): unknown {
  if (signal?.aborted || !isBuiltInError(error, "TypeError")) return error;
  return new ApiV2NetworkError(error);
}

/** Reads a JSON body, wrapping a `SyntaxError` as `malformedJson` and a read failure as a network error. */
export async function readJsonBody(response: Response, signal?: AbortSignal | null): Promise<unknown> {
  try {
    return await response.json();
  } catch (error) {
    if (!signal?.aborted && isBuiltInError(error, "SyntaxError")) {
      throw new ApiV2UnexpectedResponseError("malformedJson", {
        status: response.status,
        media: responseMedia(response),
        cause: error,
      });
    }
    throw transportFailure(error, signal);
  }
}
