import { useQuery } from "@tanstack/react-query";
import React from "react";
import { useTranslation } from "react-i18next";
import axios from "@/common/axios";
import type { Person, PersonAttrs } from "@/stores/definitions/Person";
import type { Fetched } from "@/util/fetchingData";
import useOauthToken from "../auth/useOauthToken";
import { deploymentPropertyQueryClient } from "./deploymentPropertyQueryClient";
import { ensureWhoAmIInvalidation, whoAmIQueryOptions } from "./whoAmIQuery";

function toCurrentUser(data: PersonAttrs): Person {
  return {
    id: data.id,
    username: data.username,
    firstName: data.firstName,
    lastName: data.lastName,
    hasPiRole: data.hasPiRole,
    hasSysAdminRole: data.hasSysAdminRole,
    email: data.email,
    bench: null,
    workbenchId: data.workbenchId,
    getBench: () => Promise.reject(new Error("Not implemented by this Person implementation")),
    isCurrentUser: true,
    fullName: `${data.firstName} ${data.lastName}`,
    label: `${data.firstName} ${data.lastName} (${data.username})`,
  };
}

/**
 * Get the current user's information from the /api/v1/userDetails/whoami
 * endpoint. Every caller on the page shares one request; see whoAmIQuery.ts.
 */
export default function useWhoAmI(): Fetched<Person> {
  const { getToken } = useOauthToken();
  const { t } = useTranslation("common");

  React.useEffect(() => {
    ensureWhoAmIInvalidation();
  }, []);

  const query = useQuery(
    whoAmIQueryOptions(
      async () =>
        (
          await axios.get<PersonAttrs>("/api/v1/userDetails/whoami", {
            headers: { Authorization: `Bearer ${await getToken()}` },
          })
        ).data,
    ),
    deploymentPropertyQueryClient,
  );

  // A failed background reread (after a profile event) keeps the last good
  // user rather than replacing it with an error.
  const errorMessage =
    query.data === undefined && query.status === "error"
      ? query.error instanceof Error
        ? query.error.message
        : t("apiErrors.unknown")
      : null;

  // Callers list the result in effect dependencies (ShareDialog refetches its
  // share options when it changes), so it must keep its identity across renders.
  return React.useMemo((): Fetched<Person> => {
    if (query.data !== undefined) return { tag: "success", value: toCurrentUser(query.data) };
    if (errorMessage !== null) return { tag: "error", error: errorMessage };
    return { tag: "loading" };
  }, [query.data, errorMessage]);
}
