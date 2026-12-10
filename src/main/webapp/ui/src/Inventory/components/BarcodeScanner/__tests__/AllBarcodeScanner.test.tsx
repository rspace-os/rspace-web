import { act, fireEvent, render, screen } from "@testing-library/react";
import "@/__tests__/__mocks__/barcode-detection-api";
import Button from "@mui/material/Button";
import { ThemeProvider } from "@mui/material/styles";
import { delay } from "es-toolkit";
import { useState } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";
import type { Barcode } from "@/util/barcode";
import materialTheme from "../../../../theme";
import AllBarcodeScanner, { SCAN_INTERVAL } from "../AllBarcodeScanner";
import BarcodeScanner from "../BarcodeScanner";
import type { BarcodeInput } from "../BarcodeScannerSkeleton";

const OPEN_LABEL = "Open scanner";
const CANCEL_LABEL = "common:actions.cancel";

function fakeStream() {
  const track = { stop: vi.fn<() => void>() };
  return { stream: { getTracks: () => [track] } as unknown as MediaStream, track };
}

function stubGetUserMedia(...results: Array<Promise<MediaStream>>) {
  const getUserMedia = vi.fn<() => Promise<MediaStream>>();
  for (const result of results) getUserMedia.mockReturnValueOnce(result);
  Object.defineProperty(navigator, "mediaDevices", { configurable: true, value: { getUserMedia } });
  return getUserMedia;
}

async function advance(ms: number) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

function spyOnDetect() {
  return vi.spyOn(window.BarcodeDetector.prototype, "detect");
}

function renderScanner(onScan = vi.fn<(input: BarcodeInput) => void>()) {
  return render(
    <ThemeProvider theme={materialTheme}>
      <AllBarcodeScanner open onClose={vi.fn()} onScan={onScan} />
    </ThemeProvider>,
  );
}

function ScannerHarness({ onScan }: { onScan: (input: BarcodeInput) => void }) {
  const [open, setOpen] = useState(false);
  return (
    <ThemeProvider theme={materialTheme}>
      <Button onClick={() => setOpen(true)}>{OPEN_LABEL}</Button>
      <BarcodeScanner open={open} onClose={() => setOpen(false)} onScan={onScan} />
    </ThemeProvider>
  );
}

// user-event clicks never settle under fake timers here; fireEvent is synchronous.
function click(name: string) {
  fireEvent.click(screen.getByRole("button", { name }));
}

describe("AllBarcodeScanner", () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    // The first test relies on navigator.mediaDevices being absent, as it is in jsdom.
    Reflect.deleteProperty(navigator, "mediaDevices");
  });

  test("Should submit the first detected barcode automatically.", async () => {
    vi.spyOn(HTMLVideoElement.prototype, "play").mockImplementation(() => Promise.resolve());
    const onScan = vi.fn<(input: BarcodeInput) => void>();
    const onClose = vi.fn<() => void>();
    render(
      <ThemeProvider theme={materialTheme}>
        <AllBarcodeScanner open onClose={onClose} onScan={onScan} />
      </ThemeProvider>,
    );
    /*
     * Wait a second because the barcode scanner checks for a barcode once per
     * second. The extra 100ms is just to ensure that this code doesn't execute
     * before the onScan call.
     */
    await act(async () => {
      await delay(1100);
    });

    /*
     * This mocked value comes from src/__tests__/__mocks__/barcode-detection-api.ts
     */
    expect(onScan).toHaveBeenCalledWith({
      rawValue: "foo",
      format: "qr_code",
    });
    expect(onClose).toHaveBeenCalled();
  });

  test("stops the camera when the scanner closes before the camera starts", async () => {
    vi.useFakeTimers();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const detect = spyOnDetect();
    const cameraRequest = Promise.withResolvers<MediaStream>();
    stubGetUserMedia(cameraRequest.promise);
    const { stream, track } = fakeStream();

    const { unmount } = renderScanner();
    unmount();
    cameraRequest.resolve(stream);
    await advance(3 * SCAN_INTERVAL);

    expect(track.stop).toHaveBeenCalled();
    expect(detect).not.toHaveBeenCalled();
  });

  test("stops scanning when the scanner closes while the video is starting", async () => {
    vi.useFakeTimers();
    const playback = Promise.withResolvers<void>();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockReturnValue(playback.promise);
    const detect = spyOnDetect();
    const { stream, track } = fakeStream();
    stubGetUserMedia(Promise.resolve(stream));

    const { unmount } = renderScanner();
    await advance(0);
    unmount();
    playback.resolve();
    await advance(3 * SCAN_INTERVAL);

    // main already stopped the track here; the scan loop starting after close is the regression.
    expect(track.stop).toHaveBeenCalled();
    expect(detect).not.toHaveBeenCalled();
  });

  test("ignores a barcode detected after the scanner closed", async () => {
    vi.useFakeTimers();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const detection = Promise.withResolvers<Array<Barcode>>();
    const detect = spyOnDetect().mockReturnValue(detection.promise);
    stubGetUserMedia(Promise.resolve(fakeStream().stream));
    const onScan = vi.fn<(input: BarcodeInput) => void>();

    const { unmount } = renderScanner(onScan);
    await advance(SCAN_INTERVAL);
    expect(detect).toHaveBeenCalledTimes(1);
    unmount();
    detection.resolve([{ rawValue: "late", format: "qr_code" }]);
    await advance(3 * SCAN_INTERVAL);

    expect(detect).toHaveBeenCalledTimes(1);
    expect(onScan).not.toHaveBeenCalled();
  });

  test("ignores a barcode detected after Cancel while the dialog is closing", async () => {
    vi.useFakeTimers();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const detection = Promise.withResolvers<Array<Barcode>>();
    const detect = spyOnDetect().mockReturnValue(detection.promise);
    const { stream, track } = fakeStream();
    stubGetUserMedia(Promise.resolve(stream));
    const onScan = vi.fn<(input: BarcodeInput) => void>();
    render(<ScannerHarness onScan={onScan} />);

    click(OPEN_LABEL);
    await advance(SCAN_INTERVAL);
    expect(detect).toHaveBeenCalledTimes(1);
    click(CANCEL_LABEL);
    detection.resolve([{ rawValue: "late", format: "qr_code" }]);
    await advance(0);

    // The exit transition keeps the scanner mounted.
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(onScan).not.toHaveBeenCalled();
    expect(track.stop).toHaveBeenCalled();
    await advance(500);
    expect(onScan).not.toHaveBeenCalled();
  });

  test("ignores a detection that fails after the scanner closed", async () => {
    vi.useFakeTimers();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const detection = Promise.withResolvers<Array<Barcode>>();
    const detect = spyOnDetect().mockReturnValue(detection.promise);
    stubGetUserMedia(Promise.resolve(fakeStream().stream));
    const onScan = vi.fn<(input: BarcodeInput) => void>();

    const { unmount } = renderScanner(onScan);
    await advance(SCAN_INTERVAL);
    expect(detect).toHaveBeenCalledTimes(1);
    unmount();
    // On main this rejection escapes as an unhandled rejection and fails the run.
    detection.reject(new DOMException("detector closed", "InvalidStateError"));
    await advance(3 * SCAN_INTERVAL);

    expect(onScan).not.toHaveBeenCalled();
  });

  test("a closed scanner leaves a reopened one alone", async () => {
    vi.useFakeTimers();
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const firstRequest = Promise.withResolvers<MediaStream>();
    const first = fakeStream();
    const second = fakeStream();
    stubGetUserMedia(firstRequest.promise, Promise.resolve(second.stream));
    const onScan = vi.fn<(input: BarcodeInput) => void>();
    render(<ScannerHarness onScan={onScan} />);

    click(OPEN_LABEL);
    click(CANCEL_LABEL);
    await advance(500);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();

    click(OPEN_LABEL);
    await advance(0);
    firstRequest.resolve(first.stream);
    await advance(0);

    expect(first.track.stop).toHaveBeenCalled();
    expect(second.track.stop).not.toHaveBeenCalled();
    expect(screen.queryByText("inventory:barcodeScanner.loading")).not.toBeInTheDocument();

    await advance(SCAN_INTERVAL);
    expect(onScan).toHaveBeenCalledTimes(1);
    expect(onScan).toHaveBeenCalledWith({ rawValue: "foo", format: "qr_code" });
  });
});
