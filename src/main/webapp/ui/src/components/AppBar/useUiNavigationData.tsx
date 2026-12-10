import { useQuery } from "@tanstack/react-query";
import React from "react";
import axios from "@/common/axios";
import useOauthToken from "../../hooks/auth/useOauthToken";
import type * as FetchingData from "../../util/fetchingData";
import * as Parsers from "../../util/parsers";
import Result from "../../util/result";
import { uiNavigationDataQueryClient, uiNavigationDataQueryKey } from "./uiNavigationDataQueryClient";

/**
 * The state required to display the conditional parts of the AppBar.
 */
export type UiNavigationData = {
  userDetails: {
    email: string;
    orcidId: null | string;
    orcidAvailable: boolean;
    fullName: string;
    username: string;
    profileImgSrc: null | string;
  };
  visibleTabs: {
    published: boolean;
    inventory: boolean;
    system: boolean;
    myLabGroups: boolean;
  };
  extraHelpLinks: {
    label: string;
    url: string;
  }[];
  bannerImgSrc: string;
  operatedAs: boolean;
  nextMaintenance: null | { startDate: Date };
  updateBannerVersion: null | string;
};

interface UserRenameEvent extends CustomEvent {
  detail: { fullName: string };
}

interface UserSetOrcidEvent extends CustomEvent {
  detail: { orcidId: string | null };
}

interface UserSetEmailEvent extends CustomEvent {
  detail: { email: string };
}

function parseUiNavigationData(data: unknown): UiNavigationData {
  return Parsers.isObject(data)
    .flatMap(Parsers.isNotNull)
    .flatMap((obj) => {
      try {
        const email = Parsers.objectPath(["userDetails", "email"], obj).flatMap(Parsers.isString).elseThrow();
        const orcidId = Parsers.objectPath(["userDetails", "orcidId"], obj)
          .flatMap((o) => Parsers.isString(o).orElseTry(() => Parsers.isNull(o)))
          .elseThrow();
        const orcidAvailable = Parsers.objectPath(["userDetails", "orcidAvailable"], obj)
          .flatMap(Parsers.isBoolean)
          .elseThrow();
        const fullName = Parsers.objectPath(["userDetails", "fullName"], obj).flatMap(Parsers.isString).elseThrow();
        const username = Parsers.objectPath(["userDetails", "username"], obj).flatMap(Parsers.isString).elseThrow();
        const profileImgSrc = Parsers.objectPath(["userDetails", "profileImgSrc"], obj)
          .flatMap((o) => Parsers.isString(o).orElseTry(() => Parsers.isNull(o)))
          .elseThrow();
        const published = Parsers.objectPath(["visibleTabs", "published"], obj).flatMap(Parsers.isBoolean).elseThrow();
        const inventory = Parsers.objectPath(["visibleTabs", "inventory"], obj).flatMap(Parsers.isBoolean).elseThrow();
        const system = Parsers.objectPath(["visibleTabs", "system"], obj).flatMap(Parsers.isBoolean).elseThrow();
        const myLabGroups = Parsers.objectPath(["visibleTabs", "myLabGroups"], obj)
          .flatMap(Parsers.isBoolean)
          .elseThrow();
        const bannerImgSrc = Parsers.objectPath(["bannerImgSrc"], obj).flatMap(Parsers.isString).elseThrow();
        const extraHelpLinks: UiNavigationData["extraHelpLinks"] = Parsers.objectPath(["extraHelpLinks"], obj)
          .flatMap(Parsers.isArray)
          .orElse([]) as UiNavigationData["extraHelpLinks"];
        const operatedAs = Parsers.objectPath(["operatedAs"], obj).flatMap(Parsers.isBoolean).elseThrow();
        const nextMaintenance = Parsers.objectPath(["nextMaintenance"], obj)
          .flatMap((o) =>
            Parsers.isObject(o)
              .flatMap(Parsers.isNotNull)
              .flatMap((nextMaintenanceObj) =>
                Parsers.objectPath(["startDate"], nextMaintenanceObj)
                  .flatMap(Parsers.isString)
                  .flatMap(Parsers.parseDate)
                  .map((startDate) => ({ startDate })),
              )
              .orElseTry(() => Parsers.isNull(o)),
          )
          .elseThrow();
        const updateBannerVersion = Parsers.objectPath(["updateBannerVersion"], obj)
          .flatMap(Parsers.isString)
          .orElse(null);
        return Result.Ok({
          userDetails: {
            email,
            orcidId,
            orcidAvailable,
            fullName,
            username,
            profileImgSrc,
          },
          visibleTabs: {
            published,
            inventory,
            system,
            myLabGroups,
          },
          bannerImgSrc,
          extraHelpLinks,
          operatedAs,
          nextMaintenance,
          updateBannerVersion,
        });
      } catch (e) {
        return Result.Error<UiNavigationData>([
          new Error("Could not parse response from /uiNavigationData", {
            cause: e,
          }),
        ]);
      }
    })
    .elseThrow();
}

/*
 * User-detail changes announced before the first response arrives. They are
 * applied to that response so that it does not overwrite them.
 */
let pendingUserDetails: Partial<UiNavigationData["userDetails"]> = {};

function updateUserDetails(change: Partial<UiNavigationData["userDetails"]>): void {
  if (!uiNavigationDataQueryClient.getQueryData(uiNavigationDataQueryKey)) {
    pendingUserDetails = { ...pendingUserDetails, ...change };
    return;
  }
  uiNavigationDataQueryClient.setQueryData<UiNavigationData>(uiNavigationDataQueryKey, (uiData) =>
    uiData ? { ...uiData, userDetails: { ...uiData.userDetails, ...change } } : uiData,
  );
}

let listeningForUserDetailChanges = false;

function listenForUserDetailChanges(): void {
  if (listeningForUserDetailChanges) return;
  listeningForUserDetailChanges = true;
  window.addEventListener("USER_RENAME", (event) => {
    updateUserDetails({ fullName: (event as UserRenameEvent).detail.fullName });
  });
  window.addEventListener("USER_SET_ORCID", (event) => {
    updateUserDetails({ orcidId: (event as UserSetOrcidEvent).detail.orcidId });
  });
  window.addEventListener("USER_SET_EMAIL", (event) => {
    updateUserDetails({ email: (event as UserSetEmailEvent).detail.email });
  });
}

async function fetchUiNavigationData(getToken: () => Promise<string>): Promise<UiNavigationData> {
  try {
    const token = await getToken();
    const { data } = await axios.get<unknown>("/api/v1/userDetails/uiNavigationData", {
      headers: {
        Authorization: `Bearer ${token}`,
      },
    });
    const uiData = parseUiNavigationData(data);
    return { ...uiData, userDetails: { ...uiData.userDetails, ...pendingUserDetails } };
  } catch (e) {
    console.error(e);
    throw e;
  } finally {
    pendingUserDetails = {};
  }
}

/**
 * This hook fetches the state required to display the conditional parts of
 * the AppBar.
 *
 * The data is fetched at most once per page load and shared by every
 * component and React island on the page through
 * `uiNavigationDataQueryClient`. The USER_RENAME, USER_SET_ORCID, and
 * USER_SET_EMAIL window events update that shared copy, so components mounted
 * after such an event see the new value without another request. The
 * listeners are added once, by the first component to use this hook.
 */
export default function useUiNavigationData(): FetchingData.Fetched<UiNavigationData> {
  const { getToken } = useOauthToken();

  React.useEffect(listenForUserDetailChanges, []);

  const query = useQuery(
    {
      queryKey: uiNavigationDataQueryKey,
      queryFn: () => fetchUiNavigationData(getToken),
      staleTime: Infinity,
      gcTime: Infinity,
      retry: false,
    },
    uiNavigationDataQueryClient,
  );

  if (query.isPending) return { tag: "loading" };
  if (query.isError) return { tag: "error", error: query.error.message };
  return { tag: "success", value: query.data };
}
