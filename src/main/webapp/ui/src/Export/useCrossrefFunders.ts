import type { AutocompleteInputChangeReason } from "@mui/material/Autocomplete";
import type React from "react";
import { useState } from "react";
import axios from "@/common/axios";

/**
 * Looks up the funders that match what the user types into Dryad's funder
 * field, using Crossref's API.
 *
 * @param onFundersFetched Called after each successful lookup.
 * @return The funders found by the latest lookup, and an input change handler
 *         for the funder field that runs a lookup once three or more
 *         characters have been typed.
 */
export default function useCrossrefFunders(onFundersFetched: () => void): {
  crossrefFunders: Array<{ name: string }>;
  handleFetchCrossrefFunder: (
    event: React.SyntheticEvent<Element, Event>,
    searchTerm: string,
    reason: AutocompleteInputChangeReason,
  ) => void;
} {
  const [crossrefFunders, setCrossrefFunders] = useState<Array<{ name: string }>>([]);

  const fetchCrossrefFunders = async (query: string) => {
    try {
      const searchParams = new URLSearchParams();
      if (query) {
        searchParams.append("query", query);
      }
      const { data } = await axios.get<{
        message: { items: Array<{ name: string }> };
      }>("https://api.crossref.org/funders", {
        params: searchParams,
      });
      setCrossrefFunders(data.message.items);
      onFundersFetched();
    } catch (error) {
      console.error("Error retrieving funders from crossref API:", error);
    }
  };

  const handleFetchCrossrefFunder = (
    _event: React.SyntheticEvent<Element, Event>,
    searchTerm: string,
    reason: AutocompleteInputChangeReason,
  ) => {
    if (searchTerm && searchTerm.length > 2 && reason === "input") {
      void fetchCrossrefFunders(searchTerm);
    }
  };

  return { crossrefFunders, handleFetchCrossrefFunder };
}
