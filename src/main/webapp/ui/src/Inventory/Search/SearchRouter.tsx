import Alert from "@mui/material/Alert";
import AlertTitle from "@mui/material/AlertTitle";
import Box from "@mui/material/Box";
import Link from "@mui/material/Link";
import { observer } from "mobx-react-lite";
import React, { useContext, useEffect, useRef } from "react";
import { useTranslation } from "react-i18next";
import { useNavigationType } from "react-router";
import { UiPreferences } from "../../hooks/api/useUiPreference";
import { mkAlert } from "../../stores/contexts/Alert";
import NavigateContext, { type UseLocation } from "../../stores/contexts/Navigate";
import SearchContext from "../../stores/contexts/Search";
import type { CoreFetcherArgs } from "../../stores/definitions/Search";
import { parseCoreFetcherArgsFromUrl } from "../../stores/models/Fetcher/CoreFetcher";
import useStores from "../../stores/use-stores";
import { getErrorMessage, UserCancelledAction } from "../../util/error";
import Header from "../components/Layout/Header";
import Layout from "../components/Layout/Layout2x1";
import Sidebar from "../components/Layout/Sidebar";
import Main from "../Main";
import { invalidResultType } from "./invalidResultType";
import LeftPanelView from "./LeftPanelView";
import MainSearchNavigationContext from "./MainSearchNavigationContext";
import { permalinkGlobalId } from "./permalinkGlobalId";
import RightPanelView from "./RightPanelView";

type SearchRouterArgs = {
  paramsOverride?: CoreFetcherArgs;
};

const SearchRouter = observer(({ paramsOverride }: SearchRouterArgs) => {
  const { t } = useTranslation("inventory");
  const { searchStore, uiStore } = useStores();
  const { search } = searchStore;

  const { useNavigate, useLocation } = useContext(NavigateContext);
  const navigate = useNavigate();
  const location: UseLocation = useLocation();
  const invalidType = paramsOverride ? null : invalidResultType(new URLSearchParams(location.search));
  const navigationType = useNavigationType();

  const searchFor = async (params: CoreFetcherArgs) => {
    try {
      await search.setupAndPerformInitialSearch(params);
    } catch (error) {
      console.error(error);
      uiStore.addAlert(
        mkAlert({
          title: t("search.errors.searchFailed"),
          message: getErrorMessage(error, t("errors.unknownReason")),
          variant: "error",
          isInfinite: true,
        }),
      );
    }
  };

  useEffect(() => {
    void (async () => {
      if (invalidType !== null) return;
      await searchFor(paramsOverride ?? parseCoreFetcherArgsFromUrl(new URLSearchParams(location.search)));

      if (paramsOverride?.permalink) {
        try {
          await search.setActiveResult();
          uiStore.setVisiblePanel("right");
        } catch (e) {
          if (e instanceof UserCancelledAction) return;
          throw e;
        }
      }
    })();
  }, [paramsOverride]);

  // The query string already searched for, so that the first render does not search twice.
  const searchedQueryString = useRef(location.search);
  useEffect(() => {
    if (location.search === searchedQueryString.current) return;
    searchedQueryString.current = location.search;
    /*
     * In-app navigation searches through MainSearchNavigationContext before
     * it changes the URL. Back and Forward change the URL without it, so the
     * search for the restored URL runs here.
     */
    if (paramsOverride || navigationType !== "POP" || invalidType !== null) return;
    void searchFor(parseCoreFetcherArgsFromUrl(new URLSearchParams(location.search)));
  }, [location.search]);

  useEffect(() => {
    search.overrideSearchOnFilter = (args: CoreFetcherArgs) => {
      // when the main search's parameters change, the URL should be updated
      navigate(`/inventory/search?${search.fetcher.generateQuery(args).toString()}`);
    };
  }, [search]);

  const sidebarId = React.useId();

  return (
    <>
      <title>
        {paramsOverride?.permalink
          ? t("pageTitleWithContext", {
              pageContext: permalinkGlobalId(paramsOverride.permalink),
            })
          : t("pageTitle")}
      </title>
      <Header sidebarId={sidebarId} />
      <Box sx={{ display: "flex", height: "calc(100% - 48px)" }}>
        <Sidebar id={sidebarId} />
        <Main>
          {invalidType === null ? (
            <Layout colLeft={<LeftPanelView />} colRight={<RightPanelView />} />
          ) : (
            <Box sx={{ p: 2 }}>
              <Alert severity="error">
                <AlertTitle>{t("search.errors.invalidResultType.title")}</AlertTitle>
                {t("search.errors.invalidResultType.body", { resultType: invalidType })}{" "}
                <Link
                  href="/inventory/search"
                  onClick={(event) => {
                    event.preventDefault();
                    navigate("/inventory/search");
                  }}
                >
                  {t("search.errors.invalidResultType.recoveryLink")}
                </Link>
              </Alert>
            </Box>
          )}
        </Main>
      </Box>
    </>
  );
});

/*
 * React contexts cannot be used inside the component in which they are defined
 * (see https://react.dev/reference/react/useContext#caveats). By defining the
 * Search Context and Navigate Context (via MainSearchNavigationContext) in
 * this wrapper component, SearchRouter may use them.
 */
function SearchRouterWrapper({ paramsOverride }: SearchRouterArgs): React.ReactNode {
  const { searchStore } = useStores();
  return (
    <UiPreferences>
      <SearchContext.Provider
        value={{
          search: searchStore.search,
          differentSearchForSettingActiveResult: searchStore.search,
        }}
      >
        <MainSearchNavigationContext>
          <SearchRouter paramsOverride={paramsOverride} />
        </MainSearchNavigationContext>
      </SearchContext.Provider>
    </UiPreferences>
  );
}

export default observer(SearchRouterWrapper);
