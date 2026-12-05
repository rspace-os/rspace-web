import "@/modules/common/styles/index.css";
import { composeStories } from "@storybook/tanstack-react";
import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import { RenderFieldsPage } from "./pageObjects/RenderFieldsPage";
import * as stories from "./RenderFields.stories";

const { Default } = composeStories(stories);
const form = new RenderFieldsPage();

afterEach(() => {
  cleanup();
});

describe("RelationshipField", () => {
  test("reads and writes a to-one relationship value", async () => {
    render(<Default />);

    await expect.element(form.owner).toHaveValue("Ada Lovelace");
    await form.chooseOwner("Grace Hopper");
    await form.addCollaborator("Katherine Johnson");
    await form.removeCollaborator("Grace Hopper");

    await expect.element(form.values).toMatchTextContent('"ownerId":{"relationTo":"users","value":"user-2"}');
    await expect.element(form.values).toMatchTextContent('"collaboratorIds":[{"relationTo":"users","value":"user-3"}]');
  });

  test("renders React content supplied for a relationship option", async () => {
    render(<Default />);

    await form.openOwner();

    await expect.element(form.richRelationshipContent).toBeVisible();
  });
});
