import { describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/useOauthToken";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import axios from "@/common/axios";
import Alerts from "../../../components/Alerts/Alerts";
import RsSet from "../../../util/set";
import { rootDestination, useGalleryActions } from "../useGalleryActions";
import { Description, dummyId, LocalGalleryFile } from "../useGalleryListing";

describe("useGalleryActions", () => {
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

  describe("uploadFilesToFilestore", () => {
    function TestingUploadComponent({ files }: { files: ReadonlyArray<File> }) {
      const { uploadFilesToFilestore } = useGalleryActions();
      return (
        <button type="button" onClick={() => void uploadFilesToFilestore(7, "dir/sub", files)}>
          {"click me"}
        </button>
      );
    }

    test("sends one multipart request per file into the filestore folder", async () => {
      const user = userEvent.setup();
      const mockAxios = new MockAdapter(axios);
      mockAxios.onPost("filestores/7/upload").reply(201, {});
      render(
        <Alerts>
          <TestingUploadComponent files={[new File(["a"], "a.txt"), new File(["b"], "b.txt")]} />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      expect(await screen.findByText("gallery:actions.upload.success")).toBeVisible();
      const bodies = mockAxios.history.post.map((r) => r.data as FormData);
      expect(bodies.map((b) => (b.get("file") as File).name)).toEqual(["a.txt", "b.txt"]);
      expect(bodies.map((b) => b.get("path"))).toEqual(["dir/sub", "dir/sub"]);
    });

    describe("with English text", () => {
      setupRealAppI18n();

      test("tells the user which files were saved under a numbered name", async () => {
        const user = userEvent.setup();
        const mockAxios = new MockAdapter(axios);
        mockAxios
          .onPost("filestores/7/upload")
          .replyOnce(201, { fileInfoDetails: [{ fileName: "dir/sub/a (1).txt", succeeded: true }] })
          .onPost("filestores/7/upload")
          .replyOnce(201, { fileInfoDetails: [{ fileName: "dir/sub/b.txt", succeeded: true }] });
        render(
          <Alerts>
            <TestingUploadComponent files={[new File(["a"], "a.txt"), new File(["b"], "b.txt")]} />
          </Alerts>,
        );

        await user.click(screen.getByRole("button", { name: "click me" }));

        expect(
          await screen.findByText("This name was already taken, so the file was saved as: a.txt → a (1).txt"),
        ).toBeVisible();
        expect(screen.getByText("Successfully uploaded files.")).toBeVisible();
      });

      test("still names the renamed files when another file fails", async () => {
        const user = userEvent.setup();
        const mockAxios = new MockAdapter(axios);
        mockAxios
          .onPost("filestores/7/upload")
          .replyOnce(201, { fileInfoDetails: [{ fileName: "dir/sub/a (1).txt", succeeded: true }] })
          .onPost("filestores/7/upload")
          .replyOnce(400, { errors: ["Upload failed"] });
        render(
          <Alerts>
            <TestingUploadComponent files={[new File(["a"], "a.txt"), new File(["b"], "b.txt")]} />
          </Alerts>,
        );

        await user.click(screen.getByRole("button", { name: "click me" }));

        expect(
          await screen.findByText("This name was already taken, so the file was saved as: a.txt → a (1).txt"),
        ).toBeVisible();
        expect(screen.getByText("Failed to upload 1 of 2 files.")).toBeVisible();
      });
    });

    test("names each file that failed, with the server's reason", async () => {
      const user = userEvent.setup();
      const mockAxios = new MockAdapter(axios);
      mockAxios
        .onPost("filestores/7/upload")
        .replyOnce(201, {})
        .onPost("filestores/7/upload")
        .replyOnce(409, {
          errors: [
            "The name and its numbered names are all taken in this folder, or the name is too long to add a number",
          ],
        });
      render(
        <Alerts>
          <TestingUploadComponent files={[new File(["a"], "a.txt"), new File(["b"], "b.txt")]} />
        </Alerts>,
      );

      await user.click(screen.getByRole("button", { name: "click me" }));

      const toast = await screen.findByRole("alert");
      expect(toast).toMatchTextContent("gallery:actions.upload.remoteFailed");
      expect(toast).toMatchTextContent(
        "b.txt: The name and its numbered names are all taken in this folder, or the name is too long to add a number",
      );
      expect(toast).not.toMatchTextContent("a.txt:");
    });
  });
});
