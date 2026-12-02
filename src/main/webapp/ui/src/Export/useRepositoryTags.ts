import { useEffect, useState } from "react";
import type { ExportForm, ExportFormValues } from "./exportForm";
import type { Tag } from "./repositories/Tags";

/**
 * What the record tags depend on: the server collects them from the records
 * that are exported, which the selection, the format, the link depth and the
 * revisions switch decide. Other options, such as the export's name, do not
 * change the records, so editing them keeps the loaded tags and the user's
 * edits to them.
 */
export function tagsRequestKey(values: ExportFormValues): string {
  const details = values.exportDetails;
  return JSON.stringify([
    values.exportConfig.archiveType,
    values.exportSelection,
    details !== null && "maxLinkLevel" in details ? details.maxLinkLevel : null,
    details?.allVersions ?? null,
  ]);
}

/**
 * Loads the record tags of the export into the repository form when the
 * repository pane opens, so that they can be suggested as the deposit's tags.
 * Tags already loaded for the same records are kept, along with the user's
 * edits to them.
 *
 * @param form The export form, whose repository form receives the tags.
 * @param fetchTags Fetches the tags of the documents being exported.
 * @return Whether the tags are still loading.
 */
export default function useRepositoryTags(form: ExportForm, fetchTags: () => Promise<Array<Tag>>): boolean {
  const [fetchingTags, setFetchingTags] = useState(false);

  useEffect(() => {
    const requestKey = tagsRequestKey(form.state.values);
    const { tagsLoadedFor } = form.state.values.repositoryForm;
    if (tagsLoadedFor === requestKey) return;
    // tags loaded for other records do not describe this export, so drop them before the export can be sent
    if (tagsLoadedFor !== null) form.setFieldValue("repositoryForm", (s) => ({ ...s, tags: [], tagsLoadedFor: null }));
    let unmounted = false;
    void (async () => {
      setFetchingTags(true);
      try {
        const tags = await fetchTags();
        if (unmounted) return;
        form.setFieldValue("repositoryForm", (s) => ({ ...s, tags, tagsLoadedFor: requestKey }));
      } catch (e) {
        // nothing is marked as loaded, so the next visit tries again
        console.error(e);
      } finally {
        if (!unmounted) setFetchingTags(false);
      }
    })();
    return () => {
      unmounted = true;
    };
  }, []);

  return fetchingTags;
}
