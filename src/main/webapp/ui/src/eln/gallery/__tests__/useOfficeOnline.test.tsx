import { render, screen, waitFor } from "@testing-library/react";
import { delay, HttpResponse, http } from "msw";
import { describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import useOfficeOnline from "../useOfficeOnline";

function Consumer({ label }: { label: string }) {
  const { supportedExts } = useOfficeOnline({ enabled: true });
  return <output aria-label={label}>{supportedExts.size}</output>;
}

describe("useOfficeOnline", () => {
  test("concurrently mounted consumers share one request", async () => {
    let count = 0;
    server.use(
      http.get("/officeOnline/supportedExts", async () => {
        count++;
        await delay(20);
        return HttpResponse.json({ docx: {}, xlsx: {}, pptx: {} });
      }),
    );
    const labels = ["a", "b", "c"];

    render(
      <div>
        {labels.map((label) => (
          <Consumer key={label} label={label} />
        ))}
      </div>,
    );

    await waitFor(() => {
      for (const label of labels) expect(screen.getByRole("status", { name: label })).toHaveTextContent("3");
    });
    expect(count).toBe(1);
  });
});
