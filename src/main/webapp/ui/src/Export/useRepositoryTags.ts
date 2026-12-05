import { useEffect, useState } from "react";
import type { Tag } from "./repositories/Tags";

/**
 * Loads the record tags of the export once, when the repository pane opens,
 * so that they can be suggested as the deposit's tags.
 *
 * @param fetchTags Fetches the tags of the documents being exported.
 * @param onTagsLoaded Called with the tags once they have loaded.
 * @return Whether the tags are still loading.
 */
export default function useRepositoryTags(
  fetchTags: () => Promise<Array<Tag>>,
  onTagsLoaded: (tags: Array<Tag>) => void,
): boolean {
  const [fetchingTags, setFetchingTags] = useState(false);

  useEffect(() => {
    void (async () => {
      setFetchingTags(true);
      const tags = await fetchTags();
      onTagsLoaded(tags);
      setFetchingTags(false);
    })();
  }, []);

  return fetchingTags;
}
