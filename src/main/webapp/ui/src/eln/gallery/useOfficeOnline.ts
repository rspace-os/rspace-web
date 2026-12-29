import { useQuery } from "@tanstack/react-query";
import axios from "@/common/axios";
import { deploymentPropertyQueryClient, wopiSupportedExtsQueryKeys } from "@/hooks/api/deploymentPropertyQueryClient";
import * as Parsers from "../../util/parsers";

const EMPTY = new Set<string>();

/**
 * For fetching metadata about the integration with Office Online.
 *
 * The Office Online integration is used to allow users to quickly edit
 * documents that are stored in the RSpace Gallery. The document can be opened
 * in a new tab in the relevant Microsoft product, and any saved changes are
 * propagated back to RSpace as a new version of that document.
 *
 * Pass `enabled` from the `msoffice.wopi.enabled` deployment property, so that
 * no request is made while the integration is off. The set is fetched at most
 * once per page load and shared, including any in-flight request, by every
 * caller through `deploymentPropertyQueryClient`. A failed request is retried
 * the next time a caller mounts, not on window focus or reconnect.
 */
export default function useOfficeOnline({ enabled }: { enabled: boolean }): {
  /**
   * The set of file extensions supported by Office Online.
   */
  supportedExts: Set<string>;
} {
  /*
   * Whilst loading the set, and in the event that the network request fails,
   * this set is empty so that when the UI code queries whether the selected
   * file's extension is in the set it will not find it and thus the "Edit"
   * button will not be shown. This is why this is useQuery and not a suspense
   * query: it is gated by `enabled`, and callers rely on the empty set rather
   * than suspending or throwing.
   */
  const query = useQuery(
    {
      queryKey: wopiSupportedExtsQueryKeys.officeOnline,
      queryFn: async () => {
        const { data } = await axios.get<unknown>("/officeOnline/supportedExts");
        return Parsers.isObject(data)
          .flatMap(Parsers.isNotNull)
          .map((obj) => new Set(Object.keys(obj)))
          .elseThrow();
      },
      enabled,
      staleTime: Infinity,
      gcTime: Infinity,
      retry: false,
      refetchOnWindowFocus: false,
      refetchOnReconnect: false,
    },
    deploymentPropertyQueryClient,
  );
  return { supportedExts: query.data ?? EMPTY };
}
