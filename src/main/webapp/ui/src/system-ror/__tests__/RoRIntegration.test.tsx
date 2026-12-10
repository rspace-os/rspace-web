import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import RoRIntegration from "../../system-ror/RoRIntegration";
import "../RoRIntegrationEntrypoint";
import rorUpdateSucess from "./json/rorUpdateSuccess.json";
import v2ROR from "./json/v2Ror.json";

type HTMLElementWithRorRoot = HTMLElement & {
  rorRoot?: { unmount: () => void };
};

const ROR_FOR_ID = "/system/ror/rorForID/https:__rspacror_forsl____rspacror_forsl__ror.org__rspacror_forsl__";
const getWrapper = () => {
  return render(<RoRIntegration />);
};
const setupRoRMocks = (existingGlobalRoRID = "") => {
  server.use(
    http.get(`${ROR_FOR_ID}02mhbdp94`, () => HttpResponse.json(v2ROR)),
    // The server answers 400 for a malformed ID and 404 for one the registry does not know.
    http.get(`${ROR_FOR_ID}02mhbdp941`, () =>
      HttpResponse.json(
        { status: 400, title: "Bad Request", detail: "https://ror.org/02mhbdp941 is not a valid ROR" },
        { status: 400 },
      ),
    ),
    http.get(`${ROR_FOR_ID}02mhbdp92`, () => HttpResponse.json({ status: 404, title: "Not Found" }, { status: 404 })),
    http.post(`${ROR_FOR_ID}02mhbdp94`, () => HttpResponse.json(rorUpdateSucess)),
    http.delete("/system/ror/rorForID/", () => HttpResponse.json(rorUpdateSucess)),
    http.get("/system/ror/existingGlobalRoRID", () => HttpResponse.text(existingGlobalRoRID)),
  );
};
beforeEach(() => {
  setupRoRMocks();
});

afterEach(() => {
  const existingMainArea: HTMLElementWithRorRoot | null = document.getElementById("mainArea");
  existingMainArea?.rorRoot?.unmount();
  document.body.innerHTML = "";
});
const setUpComponent = () => {
  act(() => {
    getWrapper();
  });
};
async function searchForRoRDetails(user: ReturnType<typeof userEvent.setup>, term = "https://ror.org/02mhbdp94") {
  const rorInput = screen.getByRole("textbox", {
    name: "system:ror.searchTooltip",
  });
  await user.type(rorInput, term);
  expect(rorInput).toHaveValue(term);
  const searchButton = await screen.findByLabelText("common:actions.search");
  await user.click(searchButton);
}
async function assertRoRDetailsText() {
  await screen.findByText("Universidad de Los Andes");
  await screen.findByText("Bogotá, Colombia");
  await screen.findByText("system:ror.statusLabel active");
  expect(screen.getAllByRole("link", { name: "https://ror.org/02mhbdp94" })[0]).toHaveAttribute(
    "href",
    "https://ror.org/02mhbdp94",
  );
  expect(screen.getAllByRole("link", { name: "http://www.uniandes.edu.co/" })[0]).toHaveAttribute(
    "href",
    "http://www.uniandes.edu.co/",
  );
}

describe("Renders page with ROR data", () => {
  test("loads the RoR view into mainArea from the config link", async () => {
    const user = userEvent.setup();
    document.body.innerHTML = '<a href="#" id="rorRegistryLink">RoR</a><div id="mainArea">stale content</div>';

    window.dispatchEvent(new Event("load"));
    await user.click(screen.getByRole("link", { name: "RoR" }));

    await waitFor(() => expect(screen.queryByText("stale content")).not.toBeInTheDocument());
    await screen.findByText("system:ror.heading");
  });

  test("displays page with searchbar when RoR not linked", async () => {
    setUpComponent();

    await screen.findByText("system:ror.heading");
    await screen.findByRole("textbox");
    expect(screen.queryByText("A ROR ID is linked to this RSpace Instance.")).not.toBeInTheDocument();
  });
  test("displays page with no searchbar, and with Unlink button when RoR is linked", async () => {
    setupRoRMocks("https://ror.org/02mhbdp94");
    setUpComponent();
    await screen.findByText("system:ror.heading");
    await screen.findByText("system:ror.unlinkHelpText");
    expect(
      screen.getByRole("button", {
        name: "system:ror.unlinkButton",
      }),
    ).toBeInTheDocument();
    await assertRoRDetailsText();
  });

  test("displays ROR v2 details on search", async () => {
    const user = userEvent.setup();
    setUpComponent();
    await screen.findByText("system:ror.heading");
    await screen.findByRole("textbox");
    await searchForRoRDetails(user);
    await screen.findByText("system:ror.linkHelpText");
    await assertRoRDetailsText();
  });

  test("displays error when invalid ROR entered", async () => {
    const user = userEvent.setup();
    setUpComponent();
    await screen.findByText("system:ror.heading");
    await screen.findByRole("textbox");
    await searchForRoRDetails(user, "https://ror.org/02mhbdp941");
    await screen.findByText("system:ror.invalidRor");
    expect(screen.getByText("system:ror.invalidFormatHelp", { exact: false })).toBeInTheDocument();
  });

  test("displays error when ROR details not found", async () => {
    const user = userEvent.setup();
    setUpComponent();
    await screen.findByText("system:ror.heading");
    await screen.findByRole("textbox");
    await searchForRoRDetails(user, "https://ror.org/02mhbdp92");
    await screen.findByText("system:ror.notFound");
    expect(screen.queryByText("system:ror.invalidFormatHelp", { exact: false })).not.toBeInTheDocument();
  });

  test("keeps a newer ROR's details when the previous lookup's 404 arrives late", async () => {
    const user = userEvent.setup();
    let releaseNotFound!: () => void;
    const notFoundReleased = new Promise<void>((resolve) => {
      releaseNotFound = resolve;
    });
    let notFoundReplied!: () => void;
    const notFoundSent = new Promise<void>((resolve) => {
      notFoundReplied = resolve;
    });
    server.use(
      http.get(`${ROR_FOR_ID}02mhbdp92`, async () => {
        await notFoundReleased;
        notFoundReplied();
        return HttpResponse.json({ status: 404, title: "Not Found" }, { status: 404 });
      }),
    );
    setUpComponent();
    await screen.findByText("system:ror.heading");

    await searchForRoRDetails(user, "https://ror.org/02mhbdp92");
    await user.clear(screen.getByRole("textbox", { name: "system:ror.searchTooltip" }));
    await searchForRoRDetails(user);
    await assertRoRDetailsText();

    releaseNotFound();
    await notFoundSent;
    // Give the late 404 time to reach the component; nothing on the page should change.
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(screen.queryByText("system:ror.notFound")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "system:ror.linkButton" })).toBeInTheDocument();
    expect(screen.getByText("Universidad de Los Andes")).toBeInTheDocument();
  });
});
