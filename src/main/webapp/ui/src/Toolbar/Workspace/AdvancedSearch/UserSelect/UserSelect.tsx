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
  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  const [multi, setMulti] = React.useState<any[]>([]);

  // biome-ignore lint/suspicious/noExplicitAny: initial biome migration
  function handleChangeMulti(value: any) {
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
      // A link can name a user this viewer cannot see. Keep them, so that running the search again is unchanged
      const local_selected = props.selected
        .split("<<>>")
        .map((s: string) => suggestions.find((r) => r.username === s) ?? { username: s });
      handleChangeMulti(local_selected);
    }
  }, [suggestions]);

  return (
    <Autocomplete
      sx={{ flexGrow: 1, mt: "9px" }}
      options={suggestions}
      getOptionLabel={(option) =>
        option.firstName === undefined && option.lastName === undefined
          ? option.username
          : `${option.firstName ?? ""} ${option.lastName ?? ""} - ${option.username}`
      }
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
      value={multi}
      data-test-id={props.testId}
    />
  );
}
