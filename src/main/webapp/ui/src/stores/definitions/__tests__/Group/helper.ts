import fc, { type Arbitrary } from "fast-check";
import type { Group } from "../../Group";
import { arbitraryGlobalId, arbitraryId } from "../Record/helper";

export const arbitraryGroup: Arbitrary<Group> = fc.record({
  id: arbitraryId,
  globalId: arbitraryGlobalId("GP"),
  name: fc.string(),
  uniqueName: fc.string(),
  _links: fc.constant([]),
});
