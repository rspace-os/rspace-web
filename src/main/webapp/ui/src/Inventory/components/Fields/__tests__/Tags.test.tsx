import { ThemeProvider } from "@mui/material/styles";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import fc from "fast-check";
import { describe, expect, test, vi } from "vitest";
import materialTheme from "../../../../theme";
import { Optional } from "../../../../util/optional";
import Tags from "../Tags";
import "@/__tests__/__mocks__/matchMedia";
import "@/__tests__/__mocks__/muiTransitions";

window.fetch = vi.fn(() =>
  Promise.resolve({
    status: 200,
    ok: true,
    json: () => Promise.resolve({}),
  } as Response),
);
describe("Tags", () => {
  test("Should enter an error state when value is longer than 8000 characters.", () => {
    fc.assert(
      fc.property(fc.string({ minLength: 8001 }), (tag) => {
        cleanup();
        console.log(tag.length);
        const { container } = render(
          <ThemeProvider theme={materialTheme}>
            <Tags
              fieldOwner={{
                fieldValues: {
                  tags: [
                    {
                      value: tag,
                      uri: Optional.empty<string>(),
                      vocabulary: Optional.empty<string>(),
                      version: Optional.empty<string>(),
                    },
                  ],
                },
                isFieldEditable: () => true,
                setFieldsDirty: () => {},
                canChooseWhichToEdit: false,
                setFieldEditable: () => {},
                noValueLabel: {
                  tags: "",
                },
              }}
            />
          </ThemeProvider>,
        );
        expect(container).toMatchTextContent("inventory:fields.tags.validation.maxLength");
      }),
      { numRuns: 10 },
    );
  });

  describe("the metadata of an ontology tag", () => {
    const ontologyTag = {
      value: "Shared label",
      uri: Optional.present("https://example.org/a"),
      vocabulary: Optional.present("Vocabulary A"),
      version: Optional.present("1.0"),
    };
    const renderTags = ({
      tagsEditable = false,
      batchEdit = false,
      inEditSession = false,
    }: {
      tagsEditable?: boolean;
      batchEdit?: boolean;
      inEditSession?: boolean;
    }) =>
      render(
        <ThemeProvider theme={materialTheme}>
          <Tags
            fieldOwner={{
              fieldValues: { tags: [ontologyTag] },
              isFieldEditable: () => tagsEditable,
              setFieldsDirty: () => {},
              canChooseWhichToEdit: batchEdit,
              setFieldEditable: () => {},
              noValueLabel: { tags: "" },
            }}
            inEditSession={inEditSession}
          />
        </ThemeProvider>,
      );
    const openMetadata = async () => {
      await userEvent.setup().click(screen.getByRole("button", { name: "Shared label" }));
      expect(screen.getByText("https://example.org/a")).toBeVisible();
    };

    test("offers a tag search outside an edit session", async () => {
      renderTags({});
      await openMetadata();
      expect(screen.getByRole("link", { name: "common:tags.metadata.search" })).toBeVisible();
    });

    // Searching leaves the form before asking whether to discard its unsaved changes.
    test.each([
      ["while the tags are edited", { tagsEditable: true }],
      ["in batch edit with tags left unedited", { batchEdit: true }],
      ["while the surrounding form is edited", { inEditSession: true }],
    ])("offers no tag search %s", async (_, state) => {
      renderTags(state);
      await openMetadata();
      expect(screen.queryByRole("link")).not.toBeInTheDocument();
    });
  });
});
