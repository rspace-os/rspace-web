import type { AutocompleteInputChangeReason } from "@mui/material/Autocomplete";
import type React from "react";
import { useState } from "react";
import axios from "@/common/axios";

/**
 * Looks up the funders that match what the user types into Dryad's funder
 * field, using Crossref's API.
 *
 * @return The funders found by the latest lookup, and an input change handler
 *         for the funder field that runs a lookup once three or more
 *         characters have been typed.
 */
export default function useCrossrefFunders(): {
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
      // Only the local suggestion list changes, so there is nothing to send to the dialog. Not sending also stops a
      // late response from writing this form's settings into an export opened after it was closed.
      setCrossrefFunders(data.message.items);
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
