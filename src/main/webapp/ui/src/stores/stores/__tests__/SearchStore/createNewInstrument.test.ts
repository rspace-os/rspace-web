import "@/stores/stores/RootStore";
import fc from "fast-check";
import { runInAction } from "mobx";
import { afterEach, describe, expect, test, vi } from "vitest";
import { arbitraryGroup } from "../../../definitions/__tests__/Group/helper";
import {
  instrumentTemplateAttrs,
  makeMockInstrumentTemplate,
} from "../../../models/__tests__/InstrumentTemplateModel/mocking";
import getRootStore from "../../getRootStore";
import { MAX_FULL_IMAGE_BYTES } from "../../ImageStore";
import { fakeObjectUrls, imageServer } from "../imageStoreTesting";

describe("method: createNewInstrument", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    getRootStore().imageStore.maxFullImageBytes = MAX_FULL_IMAGE_BYTES;
  });

  test("Should be shared with the owner's groups by default", async () => {
    await fc.assert(
      fc.asyncProperty(fc.array(arbitraryGroup), async (groups) => {
        const { searchStore, peopleStore } = getRootStore();
        vi.spyOn(peopleStore, "fetchCurrentUsersGroups").mockImplementation(() => Promise.resolve(groups));
        const instrument = await searchStore.createNewInstrument();
        expect(instrument.sharingMode).toBe("OWNER_GROUPS");
        if (!instrument.sharedWith) throw new Error("sharedWith should be set");
        expect(instrument.sharedWith.map(({ group }) => group)).toEqual(groups);
        expect(instrument.sharedWith.every(({ shared, itemOwnerGroup }) => shared && itemOwnerGroup)).toBe(true);
      }),
    );
  });

  test("keeps a template image larger than the limit until the draft is discarded", async () => {
    const urls = fakeObjectUrls();
    const network = imageServer();
    network.serve("/images/t", 400);
    const { searchStore, peopleStore, imageStore } = getRootStore();
    imageStore.maxFullImageBytes = 10;
    vi.spyOn(peopleStore, "fetchCurrentUsersGroups").mockResolvedValue([]);
    const template = makeMockInstrumentTemplate(
      instrumentTemplateAttrs({ id: 7, _links: [{ link: "/images/t", rel: "image" }] }),
    );
    vi.spyOn(template, "fetchAdditionalInfo").mockResolvedValue(undefined);
    runInAction(() => {
      searchStore.search.activeResult = template;
    });

    const instrument = await searchStore.createNewInstrument({ templateId: 7 });
    imageStore.trim();
    const shown = instrument.image;
    expect(urls.decodes(shown)).toBe(true);

    await instrument.setEditing(false, false);

    expect(urls.decodes(shown)).toBe(false);
  });
});
