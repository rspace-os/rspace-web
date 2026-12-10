import { afterEach, describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { HttpResponse, http } from "msw/http";
import { server } from "@/__tests__/mswServer";
import axios from "@/common/axios";
import Alerts from "../../../components/Alerts/Alerts";
import RsSet from "../../../util/set";
import { rootDestination, useGalleryActions } from "../useGalleryActions";
import { Description, dummyId, LocalGalleryFile } from "../useGalleryListing";

// Tests below install Axios mock adapters; restoring the original lets the download test use MSW.
const originalAdapter = axios.defaults.adapter;

describe("useGalleryActions", () => {
  afterEach(() => {
    axios.defaults.adapter = originalAdapter;
  });

  describe("duplicateFiles", () => {
    function TestingDuplicateComponent() {
      const { duplicateFiles } = useGalleryActions();
      return (
        // biome-ignore lint/a11y/useButtonType: initial biome migration
        <button
          onClick={() => {
            void duplicateFiles(
              new RsSet([
                new LocalGalleryFile({
                  id: dummyId(),
                  globalId: "GF1",
                  name: "Foo",
                  extension: "txt",
                  creationDate: new Date(),
                  modificationDate: new Date(),
                  type: "image",
                  isSystemFolder: false,
                  isSharedFolder: false,
                  ownerId: 1,
                  ownerName: "Joe Bloggs",
                  ownerUsername: "joebloggs",
                  description: new Description({ key: "empty" }),
                  version: 1,
                  size: 1024,
                  path: [],
                  thumbnailId: null,
                  gallerySection: "Images",
                  originalImageId: null,
                  metadata: {},
                  token: "",
                }),
              ]),
            );
          }}
        >
          {"click me"}
        </button>
      );
    }
    test("errorMessages should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/copyGalleries").reply(200, {
        data: null,
        error: {
          errorMessages: ["This is a test error message."],
        },
        success: false,
        errorMsg: {
          errorMessages: ["This is a test error message."],
        },
      });
      render(
        <Alerts>
          <TestingDuplicateComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
    test("exceptionMessage should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/copyGalleries").reply(200, {
        exceptionMessage: "This is a test error message.",
        tstamp: "2024-12-10T15:12:57.591Z",
        errorId: "dvnaxNHumB",
      });
      render(
        <Alerts>
          <TestingDuplicateComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
  });
  describe("deleteFiles", () => {
    function TestingDeleteComponent() {
      const { deleteFiles } = useGalleryActions();
      return (
        // biome-ignore lint/a11y/useButtonType: initial biome migration
        <button
          onClick={() => {
            void deleteFiles(
              new RsSet([
                new LocalGalleryFile({
                  id: dummyId(),
                  globalId: "GF1",
                  name: "Foo",
                  extension: "txt",
                  creationDate: new Date(),
                  modificationDate: new Date(),
                  type: "image",
                  isSystemFolder: false,
                  isSharedFolder: false,
                  ownerId: 1,
                  ownerName: "Joe Bloggs",
                  ownerUsername: "joebloggs",
                  description: new Description({ key: "empty" }),
                  version: 1,
                  size: 1024,
                  path: [],
                  thumbnailId: null,
                  gallerySection: "Images",
                  originalImageId: null,
                  metadata: {},
                  token: "",
                }),
              ]),
            );
          }}
        >
          {"click me"}
        </button>
      );
    }
    test("errorMessages should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/deleteElementFromGallery").reply(200, {
        data: null,
        error: {
          errorMessages: ["This is a test error message."],
        },
        success: false,
        errorMsg: {
          errorMessages: ["This is a test error message."],
        },
      });
      render(
        <Alerts>
          <TestingDeleteComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
    test("exceptionMessage should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/deleteElementFromGallery").reply(200, {
        exceptionMessage: "This is a test error message.",
        tstamp: "2024-12-10T15:12:57.591Z",
        errorId: "dvnaxNHumB",
      });
      render(
        <Alerts>
          <TestingDeleteComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
  });
  describe("moveFiles", () => {
    function TestingMoveComponent() {
      const { moveFiles } = useGalleryActions();
      return (
        // biome-ignore lint/a11y/useButtonType: initial biome migration
        <button
          onClick={() => {
            void moveFiles(
              "Images",
              rootDestination(),
              new RsSet([
                new LocalGalleryFile({
                  id: dummyId(),
                  globalId: "GF1",
                  name: "Foo",
                  extension: "txt",
                  creationDate: new Date(),
                  modificationDate: new Date(),
                  type: "image",
                  isSystemFolder: false,
                  isSharedFolder: false,
                  ownerId: 1,
                  ownerName: "Joe Bloggs",
                  ownerUsername: "joebloggs",
                  description: new Description({ key: "empty" }),
                  version: 1,
                  size: 1024,
                  path: [],
                  thumbnailId: null,
                  gallerySection: "Images",
                  originalImageId: null,
                  metadata: {},
                  token: "",
                }),
              ]),
            );
          }}
        >
          {"click me"}
        </button>
      );
    }
    test("errorMessages should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/moveGalleriesElements").reply(200, {
        data: null,
        error: {
          errorMessages: ["This is a test error message."],
        },
        success: false,
        errorMsg: {
          errorMessages: ["This is a test error message."],
        },
      });
      render(
        <Alerts>
          <TestingMoveComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
    test("exceptionMessage should result in an error alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("/gallery/ajax/moveGalleriesElements").reply(200, {
        exceptionMessage: "This is a test error message.",
        tstamp: "2024-12-10T15:12:57.591Z",
        errorId: "dvnaxNHumB",
      });
      render(
        <Alerts>
          <TestingMoveComponent />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("This is a test error message.");
    });
  });
  describe("changeDescription", () => {
    function TestingChangeDescriptionComponent({ shouldFail = false }: { shouldFail?: boolean }) {
      const { changeDescription } = useGalleryActions();
      return (
        // biome-ignore lint/a11y/useButtonType: initial biome migration
        <button
          onClick={() => {
            void changeDescription(
              new LocalGalleryFile({
                id: dummyId(),
                globalId: "GF1",
                name: "Foo",
                extension: "txt",
                creationDate: new Date(),
                modificationDate: new Date(),
                type: "image",
                isSystemFolder: false,
                isSharedFolder: false,
                ownerId: 1,
                ownerName: "Joe Bloggs",
                ownerUsername: "joebloggs",
                description: new Description({
                  key: "present",
                  value: "current description",
                }),
                version: 1,
                size: 1024,
                path: [],
                thumbnailId: null,
                gallerySection: "Images",
                originalImageId: null,
                metadata: {},
                token: "",
              }),
              new Description({
                key: "present",
                value: shouldFail ? "new description that is too long".repeat(10) : "new valid description",
              }),
            ).catch(() => {
              // Expect error to be thrown and caught here
            });
          }}
        >
          {"click me"}
        </button>
      );
    }
    test("successful description update should result in success alert", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("description").reply(200, {
        success: true,
      });
      render(
        <Alerts>
          <TestingChangeDescriptionComponent shouldFail={false} />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("gallery:actions.description.updateSuccess");
    });
    test("exceptionMessage error response format should result in error toast", async () => {
      const user = userEvent.setup();

      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("description").reply(200, {
        exceptionMessage: "Something went wrong: \ndescription too long, should be max 250 chars\n\n",
        tstamp: "2025-09-15T14:17:48.775+01:00",
        errorId: "XWBuZQsJik",
      });
      render(
        <Alerts>
          <TestingChangeDescriptionComponent shouldFail={true} />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("gallery:actions.description.updateFailed");
      expect(toast).toMatchTextContent("Something went wrong: description too long, should be max 250 chars");
    });
  });
  describe("download", () => {
    afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
    });

    function makeImage() {
      return new LocalGalleryFile({
        id: 12,
        globalId: "GF12",
        name: "photo.jpg",
        extension: "jpg",
        creationDate: new Date(),
        modificationDate: new Date(),
        type: "Image",
        isSystemFolder: false,
        isSharedFolder: false,
        ownerId: 1,
        ownerName: "Joe Bloggs",
        ownerUsername: "joebloggs",
        description: new Description({ key: "empty" }),
        version: 1,
        size: 1024,
        path: [],
        thumbnailId: null,
        gallerySection: "Images",
        originalImageId: null,
        metadata: {},
        token: "",
      });
    }

    function TestingDownloadComponent({ file }: { file: LocalGalleryFile }) {
      const { download } = useGalleryActions();
      return (
        <button type="button" onClick={() => void download(new RsSet([file]))}>
          {"Download"}
        </button>
      );
    }

    test("saves through a URL of its own, which releasing the listing does not revoke", async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      let requests = 0;
      server.use(
        http.get("/api/v1/files/12/file", () => {
          requests++;
          return new HttpResponse(new Blob(["content"]));
        }),
      );
      const revokeObjectURL = vi.spyOn(URL, "revokeObjectURL");
      const clicked: Array<string> = [];
      vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
        clicked.push(this.href);
      });
      const file = makeImage();
      const previewUrl = await file.downloadHref?.();
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      render(<TestingDownloadComponent file={file} />);

      await user.click(screen.getByRole("button", { name: "Download" }));
      await vi.waitFor(() => {
        expect(clicked).toHaveLength(1);
      });
      const [downloadUrl] = clicked;
      file.deconstructor();

      expect(downloadUrl).not.toBe(previewUrl);
      await vi.waitFor(() => {
        expect(revokeObjectURL).toHaveBeenCalledWith(previewUrl);
      });
      expect(revokeObjectURL).not.toHaveBeenCalledWith(downloadUrl);
      vi.advanceTimersByTime(40_000);
      expect(revokeObjectURL).toHaveBeenCalledWith(downloadUrl);
      expect(requests).toBe(1);
    });
  });
});
