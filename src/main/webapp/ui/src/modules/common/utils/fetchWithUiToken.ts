import { jwtDecode } from "jwt-decode";
import { leaveEndedSession } from "@/modules/common/session/crossTabLogout";
import { clearStoredToken, getStoredToken, saveStoredToken } from "./auth";
import { pageLocation } from "./pageLocation";

const recoveries = new Map<string, Promise<string | undefined>>();

function refreshTokenHash(token: string): string | undefined {
  try {
    const hash = jwtDecode<{ refreshTokenHash?: unknown }>(token).refreshTokenHash;
    return typeof hash === "string" && hash ? hash : undefined;
  } catch {
    return undefined;
  }
}

function parseUiApiUrl(url: string): URL | undefined {
  // A timer can still send a request after a test's page has been torn down.
  const location = pageLocation.current();
  if (!location) return;
  const target = new URL(url, location.href);
  if (target.origin === location.origin && target.pathname.startsWith("/api/")) return target;
}

export function isUiApiUrl(url: string): boolean {
  return parseUiApiUrl(url) !== undefined;
}

/** Use a refreshed token even when a hook or query still holds the expired one. */
export function getUiAuthorization(authorization: string): string {
  const storedToken = getStoredToken();
  const hash = refreshTokenHash(authorization.slice("Bearer ".length));
  if (storedToken && hash !== undefined && hash === refreshTokenHash(storedToken)) {
    const storedIssuedAt = jwtDecode<{ iat?: number }>(storedToken).iat;
    const issuedAt = jwtDecode<{ iat?: number }>(authorization.slice("Bearer ".length)).iat;
    if (typeof storedIssuedAt === "number" && typeof issuedAt === "number" && storedIssuedAt > issuedAt) {
      return `Bearer ${storedToken}`;
    }
  }
  return authorization;
}

async function recoverSession(authorization: string, identityRejected: boolean): Promise<string | undefined> {
  // Resource permission failures also use 401. Only recover an invalid token.
  if (!identityRejected) {
    const currentIdentity = await fetch("/api/v1/userDetails/whoami", {
      headers: { Authorization: authorization, "X-Requested-With": "XMLHttpRequest" },
    });
    if (currentIdentity.status !== 401) return;
  }

  // The public controller restores the anonymous session when the document reloads.
  if (document.getElementById("public_document_view")) {
    clearStoredToken();
    pageLocation.reload();
    return;
  }

  const tokenResponse = await fetch("/userform/ajax/inventoryOauthToken", {
    headers: { "X-Requested-With": "XMLHttpRequest" },
  });
  if (tokenResponse.status === 401 || tokenResponse.status === 403) {
    clearStoredToken();
    leaveEndedSession("/login");
    return;
  }
  if (!tokenResponse.ok) return;
  // A successful HTML response is the login page reached by a redirect; error pages are not.
  if (tokenResponse.headers.get("Content-Type")?.includes("text/html")) {
    clearStoredToken();
    leaveEndedSession("/login");
    return;
  }
  const { data: token } = (await tokenResponse.json()) as { data?: unknown };
  if (typeof token !== "string" || !token) {
    clearStoredToken();
    leaveEndedSession("/login");
    return;
  }

  // Validate the replacement to avoid a reload loop for disabled accounts.
  const response = await fetch("/api/v1/userDetails/whoami", {
    headers: { Authorization: `Bearer ${token}`, "X-Requested-With": "XMLHttpRequest" },
  });
  if (!response.ok) return;
  clearStoredToken();
  saveStoredToken(token);
  // The server keeps one refresh token per user, so a matching hash means the old token
  // merely expired and requests can safely keep using the page's identity.
  const previousHash = refreshTokenHash(authorization.slice("Bearer ".length));
  if (previousHash !== undefined && previousHash === refreshTokenHash(token)) return token;
  // Reload to discard caches and page state belonging to the previous identity.
  pageLocation.reload();
}

/** Share recovery only between requests using the same rejected UI token. */
export function recoverUiToken(authorization: string, identityRejected = false): Promise<string | undefined> {
  let recovery = recoveries.get(authorization);
  if (!recovery) {
    recovery = recoverSession(authorization, identityRejected)
      .catch(() => {
        // Preserve the original 401 for the caller's error handling if recovery fails.
        console.warn("Unable to refresh the browser session token.");
        return undefined;
      })
      .finally(() => {
        recoveries.delete(authorization);
      });
    recoveries.set(authorization, recovery);
  }
  return recovery;
}

export async function fetchWithUiToken(url: string, init: RequestInit): Promise<Response> {
  const headers = new Headers(init.headers);
  let authorization = headers.get("Authorization");
  const uiApiUrl = parseUiApiUrl(url);
  const uiAuthorization = authorization?.startsWith("Bearer ");
  if (uiApiUrl && uiAuthorization && authorization) {
    authorization = getUiAuthorization(authorization);
    headers.set("Authorization", authorization);
  }
  const response = await fetch(url, { ...init, headers });
  if (response.status === 401 && uiApiUrl && uiAuthorization && authorization) {
    const identityRejected = uiApiUrl.pathname.replace(/\/$/, "") === "/api/v1/userDetails/whoami";
    const token = await recoverUiToken(authorization, identityRejected);
    if (token && (init.method ?? "GET").toUpperCase() === "GET") {
      headers.set("Authorization", `Bearer ${token}`);
      return fetch(url, { ...init, headers });
    }
  }
  return response;
}
