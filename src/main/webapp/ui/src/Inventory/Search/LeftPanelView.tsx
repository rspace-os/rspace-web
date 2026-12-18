import Box from "@mui/material/Box";
import Stack from "@mui/material/Stack";
import { observer } from "mobx-react-lite";
import React from "react";
import { useTranslation } from "react-i18next";
import { Route, Routes } from "react-router";
import { useLandmark } from "../../components/LandmarksContext";
import NavigateContext from "../../stores/contexts/Navigate";
import { globalIdDefinitions } from "../../stores/definitions/BaseRecord";
import type { CoreFetcherArgs } from "../../stores/definitions/Search";
import { hasLocation } from "../../stores/models/HasLocation";
import SubSampleModel from "../../stores/models/SubSampleModel";
import useStores from "../../stores/use-stores";
import { menuIDs } from "../../util/menuIDs";
import * as Parsers from "../../util/parsers";
import Breadcrumbs from "../components/Breadcrumbs";
import { RightPanelToggle, useIsSingleColumnLayout } from "../components/Layout/Layout2x1";
import Search from "./Search";
import SearchView from "./SearchView";

/*
 * Breadcrumbs above the search results. This is its own observer so that
 * selecting a record re-renders only the breadcrumbs, not the search header
 * and results that LeftPanelView renders.
 */
const LeftPanelBreadcrumbs = observer(function LeftPanelBreadcrumbs(): React.ReactNode {
  const { searchStore } = useStores();
  const isSingleColumnLayout = useIsSingleColumnLayout();
  const { search } = searchStore;
  const { activeResult, filteredResults, searchView } = search;
  const isTreeView = searchView === "TREE";

  const isActiveIncluded = activeResult !== null && search.isInResults(activeResult);

  const isParentContainerIncluded = Parsers.isNotNull(activeResult)
    .toOptional()
    .flatMap(hasLocation)
    .map((recordWithLocation) => recordWithLocation.allParentContainers.some((parent) => search.isInResults(parent)))
    .orElse(false);

  const { parentGlobalId } = search.fetcher;
  const inContainerSearch =
    typeof parentGlobalId === "string" && globalIdDefinitions.container.pattern.test(parentGlobalId);

  const isParentSampleIncluded = activeResult instanceof SubSampleModel && search.isInResults(activeResult.sample);

  const inContainerWithResults = inContainerSearch && filteredResults.length > 0;

  const showLeftBreadcrumbs = isSingleColumnLayout
    ? isActiveIncluded ||
      inContainerWithResults ||
      (isTreeView && (isParentContainerIncluded || isParentSampleIncluded))
    : isTreeView && inContainerWithResults;

  // fall back to the first result when the active record is not in the container we navigated to
  const recordForBreadcrumbs = inContainerSearch && !isActiveIncluded ? (filteredResults[0] ?? null) : activeResult;

  if (!showLeftBreadcrumbs || !recordForBreadcrumbs) return null;
  return <Breadcrumbs record={recordForBreadcrumbs} showCurrent={false} />;
});

function LeftPanelView(): React.ReactNode {
  const { t } = useTranslation("inventory");
  const { searchStore, uiStore } = useStores();
  const { useNavigate } = React.useContext(NavigateContext);
  const navigate = useNavigate();
  const searchNavRef = useLandmark("Search");

  // processes a change to the search query string only
  const handleSearch = (qry: string) => {
    if ([null, ""].includes(searchStore.search.fetcher.query) && !qry) return;
    let params: CoreFetcherArgs = { query: qry };

    // If entering query, show all results regardless of type or owner by default
    if ([null, ""].includes(searchStore.search.fetcher.query) && qry) {
      params = { ...params, resultType: "ALL", ownedBy: null };
    }

    navigate(`/inventory/search?${searchStore.search.fetcher.generateQuery(params).toString()}`);
  };

  return (
    <Stack
      ref={searchNavRef as React.RefObject<HTMLDivElement | null>}
      sx={{
        flexWrap: "nowrap",
        height: "100%",
        p: uiStore.alwaysVisibleSidebar ? 1 : 0,
      }}
      spacing={1}
      data-testid="MainSearch"
      role="navigation"
      aria-label={t("search.navigation.label")}
    >
      <Box sx={{ width: "100%" }}>
        <Search handleSearch={handleSearch} searchbarAdornment={<RightPanelToggle />} />
        <LeftPanelBreadcrumbs />
      </Box>
      <Box sx={{ overflow: "hidden", display: "flex", flexDirection: "column", flexGrow: 1 }}>
        <Routes>
          <Route path="/" element={<SearchView contextMenuId={menuIDs.RESULTS} />} />
        </Routes>
      </Box>
    </Stack>
  );
}

export default observer(LeftPanelView);
