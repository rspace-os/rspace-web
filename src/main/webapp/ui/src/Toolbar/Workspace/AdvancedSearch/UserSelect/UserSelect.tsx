import Autocomplete from "@mui/material/Autocomplete";
import TextField from "@mui/material/TextField";
import { useQuery } from "@tanstack/react-query";
import React, { useEffect, useRef } from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import { deploymentPropertyQueryClient } from "@/hooks/api/deploymentPropertyQueryClient";

type ViewableUser = { username: string; firstName?: string; lastName?: string };

const NO_USERS: ReadonlyArray<ViewableUser> = [];

// biome-ignore lint/suspicious/noExplicitAny: initial biome migration
export default function UserSelect(props: any) {
  const { t } = useTranslation("workspace");
  const [multi, setMulti] = React.useState<ViewableUser[]>([]);

  function handleChangeMulti(value: ViewableUser[]) {
    setMulti(value);
    props.updateSelected(value, "username");
  }

  // A plain useQuery, not a suspense query: this toolbar island has no
  // Suspense boundary, and the autocomplete just stays empty while loading.
  const { data: suggestions = NO_USERS } = useQuery(
    {
      queryKey: ["rspace.viewableUsers"],
      // The abort signal is deliberately not passed to axios: if the last
      // consumer unmounts mid-flight, the request completes and fills the cache.
      queryFn: async () => {
        const { data } = await axios.get<{ data: ReadonlyArray<ViewableUser> }>(
          "/workspace/ajax/getViewablePublicUserInfoList",
        );
        return data.data;
      },
      staleTime: 5 * 60_000,
      retry: false,
    },
    deploymentPropertyQueryClient,
  );

  // Report the preselected users once, when the list first loads, not again
  // when a background refetch replaces the cached list.
  const reportedSelected = useRef(false);
  useEffect(() => {
    if (suggestions === NO_USERS || reportedSelected.current) return;
    reportedSelected.current = true;
    if (props.selected) {
      // A restored username that is no longer in the list keeps a bare entry,
      // so the search still filters by it rather than dropping the constraint.
      const local_selected = props.selected
        .split("<<>>")
        .map((s: string) => suggestions.find((r) => r.username === s) ?? { username: s });
      handleChangeMulti(local_selected);
    }
  }, [suggestions]);

  // Show each selection as the latest list has it, so a refetch updates the
  // chip labels; a username the list lacks keeps its saved entry.
  const value = multi.map((m) => suggestions.find((s) => s.username === m.username) ?? m);
  const unresolved = value.filter((v) => !suggestions.includes(v));
  const options = unresolved.length > 0 ? [...suggestions, ...unresolved] : suggestions;

  return (
    <Autocomplete
      sx={{ flexGrow: 1, mt: "9px" }}
      options={options}
      getOptionLabel={(option) => {
        const name = [option.firstName, option.lastName].filter(Boolean).join(" ");
        return name ? `${name} - ${option.username}` : option.username;
      }}
      // A refetch replaces the option objects, so match selections by username.
      isOptionEqualToValue={(option, value) => option.username === value.username}
      onChange={(_, selection) => handleChangeMulti(selection)}
      renderInput={(props) => (
        <TextField
          {...props}
          variant="standard"
          // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
          placeholder={(props as any).error ?? t("toolbar.userSelect.placeholder")}
        />
      )}
      slotProps={{
        popupIndicator: {
          sx: {
            height: "unset !important",
            width: "unset !important",
          },
        },
      }}
      size="small"
      multiple
      value={value}
      data-test-id={props.testId}
    />
  );
}
