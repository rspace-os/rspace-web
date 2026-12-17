import { afterEach, beforeEach, describe, expect, test } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/useOauthToken";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import MockAdapter from "axios-mock-adapter";
import axios from "@/common/axios";
import { EmptyS3FilestoreRoot } from "./MainPanel.story";

const mockAxios = new MockAdapter(axios);

beforeEach(() => {
  mockAxios.onGet("/public/analyticsProperties").reply(200, { analyticsEnabled: false });
  mockAxios.onGet("/deploymentproperties/ajax/property").reply(200, false);
  mockAxios.onGet("/collaboraOnline/supportedExts").reply(200, {});
  mockAxios.onGet("/officeOnline/supportedExts").reply(200, {});
});

afterEach(() => {
  mockAxios.reset();
});

describe("dropping files from the computer onto the panel", () => {
  test("inside a filestore without direct upload never uploads them to a Gallery folder", async () => {
    render(<EmptyS3FilestoreRoot directUploadEnabled={false} />);

    fireEvent.drop(await screen.findByText("This folder is empty."), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    expect(await screen.findByText("gallery:mainPanel.cannotDropFiles")).toBeVisible();
    expect(mockAxios.history.post).toHaveLength(0);
  });

  test("inside a filestore with direct upload uploads them into the open folder", async () => {
    mockAxios.onPost("filestores/42/upload").reply(201, { fileInfoDetails: [{ fileName: "a.txt" }] });
    render(<EmptyS3FilestoreRoot directUploadEnabled />);

    fireEvent.drop(await screen.findByText("This folder is empty."), {
      dataTransfer: { files: [new File(["a"], "a.txt")] },
    });

    await waitFor(() => expect(mockAxios.history.post).toHaveLength(1));
    const [request] = mockAxios.history.post;
    expect(request.url).toBe("filestores/42/upload");
    expect((request.data as FormData).get("path")).toBe("");
  });
});
