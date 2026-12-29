import { render, screen, waitFor } from "@testing-library/react";
import { delay, HttpResponse, http } from "msw";
import { describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import { deploymentPropertyQueryClient, wopiSupportedExtsQueryKeys } from "@/hooks/api/deploymentPropertyQueryClient";
import useCollabora from "../useCollabora";

function Consumer({ enabled, label }: { enabled: boolean; label: string }) {
  const { supportedExts } = useCollabora({ enabled });
  return <output aria-label={label}>{supportedExts.size}</output>;
}

function countRequests(respond: () => Response | Promise<Response>) {
  const calls = { count: 0 };
  server.use(
    http.get("/collaboraOnline/supportedExts", () => {
      calls.count++;
      return respond();
    }),
  );
  return calls;
}

describe("useCollabora", () => {
  test("concurrently mounted consumers share one request", async () => {
    const calls = countRequests(async () => {
      await delay(20);
      return HttpResponse.json({ docx: {}, odt: {} });
    });
    const labels = ["a", "b", "c", "d", "e"];

    render(
      <div>
        {labels.map((label) => (
          <Consumer key={label} enabled label={label} />
        ))}
      </div>,
    );

    await waitFor(() => {
      for (const label of labels) expect(screen.getByRole("status", { name: label })).toHaveTextContent("2");
    });
    expect(calls.count).toBe(1);
  });

  test("sends no request while the integration is disabled", async () => {
    const calls = countRequests(() => HttpResponse.json({ docx: {} }));

    render(<Consumer enabled={false} label="disabled" />);

    await delay(50);
    expect(screen.getByRole("status", { name: "disabled" })).toHaveTextContent("0");
    expect(calls.count).toBe(0);
  });

  test("a failed request is retried on the next mount", async () => {
    let fail = true;
    const calls = countRequests(() =>
      fail ? new HttpResponse(null, { status: 500 }) : HttpResponse.json({ docx: {} }),
    );

    const { unmount } = render(<Consumer enabled label="first" />);
    await waitFor(() =>
      expect(deploymentPropertyQueryClient.getQueryState(wopiSupportedExtsQueryKeys.collabora)?.status).toBe("error"),
    );
    expect(calls.count).toBe(1);
    expect(screen.getByRole("status", { name: "first" })).toHaveTextContent("0");
    unmount();

    fail = false;
    render(<Consumer enabled label="second" />);
    await waitFor(() => expect(screen.getByRole("status", { name: "second" })).toHaveTextContent("1"));
    expect(deploymentPropertyQueryClient.getQueryState(wopiSupportedExtsQueryKeys.collabora)?.status).toBe("success");
    expect(calls.count).toBe(2);
  });
});
