import Button from "@mui/material/Button";
import { ThemeProvider } from "@mui/material/styles";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";
import materialTheme from "../../../../theme";
import BarcodeScanner from "../BarcodeScanner";
import type { BarcodeInput } from "../BarcodeScannerSkeleton";
import QrCodeScanner from "../QrCodeScanner";

const OPEN_LABEL = "Open scanner";

const { destroy, decoders } = vi.hoisted(() => ({
  destroy: vi.fn<() => void>(),
  decoders: [] as Array<(result: { data: string }) => void>,
}));

vi.mock("qr-scanner", () => ({
  default: class {
    constructor(_video: HTMLVideoElement, onDecode: (result: { data: string }) => void) {
      decoders.push(onDecode);
    }
    start(): Promise<void> {
      return Promise.resolve();
    }
    stop(): void {}
    destroy(): void {
      destroy();
    }
  },
}));

function ScannerHarness({ onScan }: { onScan: (input: BarcodeInput) => void }) {
  const [open, setOpen] = useState(false);
  return (
    <ThemeProvider theme={materialTheme}>
      <Button onClick={() => setOpen(true)}>{OPEN_LABEL}</Button>
      <BarcodeScanner open={open} onClose={() => setOpen(false)} onScan={onScan} />
    </ThemeProvider>
  );
}

describe("QrCodeScanner", () => {
  afterEach(() => {
    vi.useRealTimers();
    destroy.mockClear();
    decoders.length = 0;
  });

  test("releases the QR decoder when the scanner closes", async () => {
    const { unmount } = render(
      <ThemeProvider theme={materialTheme}>
        <QrCodeScanner open onClose={vi.fn()} onScan={vi.fn()} />
      </ThemeProvider>,
    );
    await act(async () => {});

    unmount();

    expect(destroy).toHaveBeenCalledTimes(1);
  });

  test("ignores a QR code decoded after Cancel while the dialog is closing", async () => {
    vi.useFakeTimers();
    const onScan = vi.fn<(input: BarcodeInput) => void>();
    render(<ScannerHarness onScan={onScan} />);

    // user-event clicks never settle under fake timers here; fireEvent is synchronous.
    fireEvent.click(screen.getByRole("button", { name: OPEN_LABEL }));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(decoders).toHaveLength(1);
    fireEvent.click(screen.getByRole("button", { name: "common:actions.cancel" }));
    act(() => {
      decoders[0]({ data: "late" });
    });

    // The exit transition keeps the scanner mounted.
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(onScan).not.toHaveBeenCalled();
    expect(destroy).toHaveBeenCalledTimes(1);
  });
});
