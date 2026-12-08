import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MockAdapter from "axios-mock-adapter";
import { useState } from "react";
import { describe, expect, test, vi } from "vitest";
import axios from "@/common/axios";
import DryadRepo from "../DryadRepo";

const mockAxios = new MockAdapter(axios);
describe("DryadRepo", () => {
  /*
   * Call this function like so to avoid the "not wrapped in act(...)" warning:
   *   await act(() => renderDryadRepo());
   *
   * This is because that after its initial render, DyradRepo makes a network
   * call to /directory/ajax/subject, which then triggers a re-rendering when
   * it completes.
   */
  const renderDryadRepo = ({ handleChange }: { handleChange?: (event: unknown) => void } = {}) => {
    const Wrapper = () => {
      const [fields, setFields] = useState({ title: "", description: "" });
      return (
        <DryadRepo
          repo={{
            repoName: "app.dryad",
            displayName: "Dryad",
            subjects: [],
            license: {
              licenseRequired: false,
              otherLicensePermitted: false,
              licenses: [],
            },
            repoCfg: -1,
            linkedDMPs: [],
          }}
          handleChange={(event) => {
            handleChange?.(event);
            setFields({ ...fields, [event.target.name]: event.target.value });
          }}
          handleCrossrefFunderChange={() => {}}
          handleFetchCrossrefFunder={() => {}}
          crossrefFunders={[]}
          inputValidations={{
            description: true,
            title: true,
            author: true,
            contact: true,
            subject: true,
            crossrefFunder: true,
          }}
          submitAttempt={false}
          updatePeople={() => {}}
          contacts={[]}
          authors={[]}
          funder={null}
          title={fields.title}
          description={fields.description}
          subject=""
          license={0}
        />
      );
    };
    return render(<Wrapper />);
  };
  /*
   * We then want to mock that network call so that it is not attempted for
   * real in the test runtime.
   */
  mockAxios.onGet("/directory/ajax/subject").reply(200, {
    data: {
      email: "joe.bloggs@example.com",
      fullName: "Joe Bloggs",
    },
  });
  test("Upon editing, title should be set to the entered value.", async () => {
    const user = userEvent.setup();
    const handleChange = vi.fn();

    await act(() => void renderDryadRepo({ handleChange }));
    await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.common.title" }), "foo");
    expect(handleChange).toHaveBeenLastCalledWith(
      expect.objectContaining({
        target: expect.objectContaining({
          value: "foo",
          name: "title",
        }),
      }),
    );
  });
  test("Upon editing, description should be set to the entered value.", async () => {
    const user = userEvent.setup();
    const handleChange = vi.fn();

    await act(() => void renderDryadRepo({ handleChange }));
    await user.type(screen.getByRole("textbox", { name: "workspace:export.repositories.dryad.abstract" }), "foo");
    expect(handleChange).toHaveBeenLastCalledWith(
      expect.objectContaining({
        target: expect.objectContaining({
          value: "foo",
          name: "description",
        }),
      }),
    );
  });
});
