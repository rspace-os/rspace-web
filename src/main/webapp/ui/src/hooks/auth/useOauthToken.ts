import React from "react";
import axios from "@/common/axios";
import {
  fetchOauthToken,
  getStoredToken,
  isExpiringSoon,
  saveStoredToken,
  tokenRefreshDelayMs,
} from "@/modules/common/utils/auth";

/**
 * This custom hook allows us to get a token for making calls to the API
 * endpoints that expect an API key. This started out being for Inventory
 * (hence the name of the /userform/ajax/inventoryOauthToken endpoint) but is
 * increasingly used for more and more of the product as we aim to expose more
 * of the functionality to third-parties via an open API.
 *
 * This code makes a request to the aforementioned endpoint using the user's
 * already established authenticated session based on cookies and in return
 * gets a token that can thereafter be used to make requests to the API
 * endpoints that expect an API key. To do so, do something akin to the
 * following:
 *
 *   const api = axios.create({
 *     baseURL: `/api/v1/${PART_OF_API}`,
 *     headers: {
 *       Authorization: "Bearer " + (await getToken()),
 *     },
 *   });
 *   await api.get(ENDPOINT);
 *
 * Don't worry about making execessive calls to `getToken` as the value is both
 * cached by this custom hook and by the session storage so that even on page
 * refresh calls will not be made to the endpoint. If several calls are made
 * whilst an initial network request is in flight then multiple API calls will
 * be made but this isn't generally an issue.
 *
 * This hook also automatically refreshes the token shortly before it expires, so be sure
 * to not cache the value returned by `getToken` in the components or hooks
 * that use this hook as otherwise they will fail to work when the token
 * elapses.  If the page is loaded and there is a valid token in the session
 * storage then it is used and a timer is set up to refresh the token before it
 * expires just as if the token and been fetched directly. The timer is
 * cancelled when the component using this hook unmounts.
 */
export default function useOauthToken(): { getToken: () => Promise<string> } {
  /*
   * We use a ref instead of useState to store the token because we need the
   * `getToken` function to have a stable reference. If we used useState, then
   * every time the token changes, the `getToken` useCallback would be
   * recreated (since it would depend on the token state). This would cause
   * any components using `getToken` to recreate their own useCallbacks that
   * depend on it, leading to duplicate API calls as useEffects re-run.
   *
   * With a ref, the token value can change without affecting the stability of
   * the `getToken` function reference, preventing this cascade of re-renders
   * and duplicate network requests.
   */
  const tokenRef = React.useRef<string | null>(null);
  const refreshTimerRef = React.useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const unmountedRef = React.useRef(false);

  /*
   * On unmount, cancel the pending refresh and forget the token. Forgetting it
   * matters under StrictMode, which unmounts and remounts straight away: the
   * next `getToken` then starts a new timer instead of returning a token that
   * no longer has one. A refresh still in flight at unmount schedules nothing.
   */
  React.useEffect(() => {
    unmountedRef.current = false;
    return () => {
      unmountedRef.current = true;
      clearTimeout(refreshTimerRef.current);
      tokenRef.current = null;
    };
  }, []);

  /*
   * As part of fetching a new token, we save it into session storage so that
   * after the page is reloaded we can just get it from there. This is mostly
   * for performance: the reasoning being that the content of the page cannot
   * be loaded until we have a token so rather than having all of the content
   * wait on a single blocking network call we can just persist the value
   * across page loads and only incur that penalty on the first page load.
   */
  async function fetchToken(): Promise<string> {
    const response = await axios.get<{ data: string }>("/userform/ajax/inventoryOauthToken");
    const newToken = response.data.data;
    saveStoredToken(newToken);
    return newToken;
  }

  /*
   * When the token is about to expire, this function is called which
   * recursively ensures that a new token is fetched. We also memoise that new
   * token so that subsequent calls to `getToken` will use the new one.
   */
  async function refreshToken(): Promise<void> {
    const newToken = await fetchOauthToken(fetchToken);
    if (unmountedRef.current) return;
    tokenRef.current = newToken;
    scheduleRefresh(newToken);
  }

  /*
   * If a refresh fails, usually because the session has ended, the token is
   * forgotten so that the next call to `getToken` starts again from session
   * storage or the endpoint and sets up a new timer.
   */
  function scheduleRefresh(token: string): void {
    clearTimeout(refreshTimerRef.current);
    refreshTimerRef.current = setTimeout(() => {
      refreshToken().catch(() => {
        tokenRef.current = null;
      });
    }, tokenRefreshDelayMs(token));
  }

  const getToken = React.useCallback(async () => {
    // a caller can outlive the component (e.g. an upload batch), and nothing refreshes a cached token then
    if (unmountedRef.current) {
      const stored = getStoredToken();
      return stored && !isExpiringSoon(stored) ? stored : fetchOauthToken(fetchToken);
    }

    /*
     * If this hook has been called previously and we've either already
     * fetched a token or pulled it from the session storage, then we can
     * just return it; thereby ensuring that we don't setup a new
     * `setTimeout` with each call to `getToken`.
     */
    if (tokenRef.current) return tokenRef.current;

    /*
     * If this hook has not been previously called then we preferably get the
     * token from session storage or else get it from the API endpoint.
     */
    let savedToken = getStoredToken();
    if (!savedToken) {
      savedToken = await fetchOauthToken(fetchToken);
      // The component may have unmounted while the token was being fetched.
      if (unmountedRef.current) return savedToken;
    }
    tokenRef.current = savedToken;

    /*
     * Whether the token is fetched from the API or got from the session
     * storage, we set up a timer to trigger the continuous refreshing of the
     * token. As the user navigates around and refreshes the page throughout
     * the window in which the token is valid, we want to keep setting up the
     * refresh logic so that before the token expires we get a new one, put it
     * in session storage, and the current page and all subsequent ones in
     * the next temporal window will continue to work.
     */
    scheduleRefresh(savedToken);
    return savedToken;
  }, []);

  return {
    getToken,
  };
}
