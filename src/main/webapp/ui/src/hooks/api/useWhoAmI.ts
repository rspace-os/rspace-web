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

  // Callers list the result in effect dependencies (ShareDialog refetches its
  // share options when it changes), so it must keep its identity across renders.
  return React.useMemo((): Fetched<Person> => {
    if (query.status === "pending") return { tag: "loading" };
    if (query.status === "error") {
      return {
        tag: "error",
        error: query.error instanceof Error ? query.error.message : t("apiErrors.unknown"),
      };
    }
    return { tag: "success", value: toCurrentUser(query.data) };
  }, [query.status, query.data, query.error, t]);
}
