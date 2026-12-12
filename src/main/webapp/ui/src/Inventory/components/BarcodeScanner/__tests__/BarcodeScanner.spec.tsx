import Button from "@mui/material/Button";
import { ThemeProvider } from "@mui/material/styles";
import { cleanup, render } from "@testing-library/react";
import { StrictMode, useState } from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import materialTheme from "@/theme";
import type { Barcode } from "@/util/barcode";
import BarcodeScanner from "../BarcodeScanner";
import type { BarcodeInput } from "../BarcodeScannerSkeleton";
import QrCodeScanner from "../QrCodeScanner";

const OPEN_LABEL = "Open scanner";
// qr-scanner stops the video's stream 300 ms after destroy(); wait past it.
const AFTER_DELAYED_STOP_MS = 400;
// AllBarcodeScanner scans once per second.
const AFTER_SCAN_INTERVALS_MS = 1500;

const nativeDetector = Object.getOwnPropertyDescriptor(window, "BarcodeDetector");

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, ms);
  });
}

function canvasStream(): MediaStream {
  const canvas = document.createElement("canvas");
  canvas.width = 64;
  canvas.height = 64;
  canvas.getContext("2d")?.fillRect(0, 0, 64, 64);
  return canvas.captureStream();
}

function trackState(track: MediaStreamTrack | undefined): MediaStreamTrackState | undefined {
  return track?.readyState;
}

/*
 * Each camera request gets a canvas stream that the test hands over with
 * grantCamera(), so a test can close the scanner while the request is pending.
 * The test keeps each stream's track because qr-scanner removes stopped tracks
 * from their stream.
 */
function stubCamera() {
  const tracks: Array<MediaStreamTrack> = [];
  const pending: Array<() => void> = [];
  vi.spyOn(navigator.mediaDevices, "getUserMedia").mockImplementation(() => {
    const stream = canvasStream();
    tracks.push(stream.getVideoTracks()[0]);
    return new Promise((resolve) => {
      pending.push(() => resolve(stream));
    });
  });
  return {
    tracks,
    async grantCamera() {
      await expect.poll(() => pending.length).toBeGreaterThan(0);
      for (const resolve of pending.splice(0)) resolve();
    },
  };
}

function useQrScannerLibrary() {
  Reflect.deleteProperty(window, "BarcodeDetector");
}

/* The native path, with each detect() call answered by the test. */
function stubBarcodeDetector() {
  const detections: Array<PromiseWithResolvers<Array<Barcode>>> = [];
  Object.defineProperty(window, "BarcodeDetector", {
    configurable: true,
    writable: true,
    value: class {
      detect(): Promise<Array<Barcode>> {
        const detection = Promise.withResolvers<Array<Barcode>>();
        detections.push(detection);
        return detection.promise;
      }
    },
  });
  return detections;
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

const openButton = page.getByRole("button", { name: OPEN_LABEL });
const dialog = page.getByRole("dialog", { name: "Scan a barcode" });
const cancelButton = dialog.getByRole("button", { name: "Cancel" });

async function closeScanner() {
  await cancelButton.click();
  await expect.element(dialog).not.toBeInTheDocument();
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  if (nativeDetector) Object.defineProperty(window, "BarcodeDetector", nativeDetector);
  else Reflect.deleteProperty(window, "BarcodeDetector");
});

describe("BarcodeScanner with the qr-scanner library", () => {
  beforeEach(useQrScannerLibrary);

  test("keeps the new camera running after close and reopen", async () => {
    const camera = stubCamera();
    render(<ScannerHarness onScan={vi.fn()} />);

    await openButton.click();
    await camera.grantCamera();
    await expect.poll(() => trackState(camera.tracks[0])).toBe("live");
    await closeScanner();
    await openButton.click();
    await camera.grantCamera();
    await sleep(AFTER_DELAYED_STOP_MS);

    await expect.poll(() => trackState(camera.tracks[0])).toBe("ended");
    expect(trackState(camera.tracks.at(-1))).toBe("live");
  });

  test("keeps the camera running when the scanner's effect replays", async () => {
    const camera = stubCamera();
    render(
      <StrictMode>
        <ThemeProvider theme={materialTheme}>
          <QrCodeScanner open onClose={vi.fn()} onScan={vi.fn()} />
        </ThemeProvider>
      </StrictMode>,
    );

    await camera.grantCamera();
    await sleep(AFTER_DELAYED_STOP_MS);

    expect(camera.tracks.map(trackState).filter((state) => state === "live")).toHaveLength(1);
    expect(trackState(camera.tracks.at(-1))).toBe("live");
  });

  test("stops the camera when closed before it starts", async () => {
    const camera = stubCamera();
    render(<ScannerHarness onScan={vi.fn()} />);

    await openButton.click();
    await expect.poll(() => camera.tracks.length).toBe(1);
    await closeScanner();
    await camera.grantCamera();

    await expect.poll(() => trackState(camera.tracks[0])).toBe("ended");
  });
});

describe("BarcodeScanner with the Barcode Detection API", () => {
  test("stops the camera when closed before it starts", async () => {
    const detections = stubBarcodeDetector();
    const camera = stubCamera();
    render(<ScannerHarness onScan={vi.fn()} />);

    await openButton.click();
    await expect.poll(() => camera.tracks.length).toBe(1);
    await closeScanner();
    await camera.grantCamera();

    await expect.poll(() => trackState(camera.tracks[0])).toBe("ended");
    await sleep(AFTER_SCAN_INTERVALS_MS);
    expect(detections).toHaveLength(0);
  });

  test("stops scanning when closed while the video is starting", async () => {
    const detections = stubBarcodeDetector();
    const camera = stubCamera();
    const playback = Promise.withResolvers<void>();
    const play = vi.spyOn(HTMLVideoElement.prototype, "play").mockReturnValue(playback.promise);
    render(<ScannerHarness onScan={vi.fn()} />);

    await openButton.click();
    await camera.grantCamera();
    await expect.poll(() => play.mock.calls.length).toBe(1);
    await closeScanner();
    playback.resolve();

    await expect.poll(() => trackState(camera.tracks[0])).toBe("ended");
    await sleep(AFTER_SCAN_INTERVALS_MS);
    expect(detections).toHaveLength(0);
  });

  test("ignores a barcode detected after Cancel while the dialog is closing", async () => {
    const detections = stubBarcodeDetector();
    const camera = stubCamera();
    // Headless WebKit does not start playing a canvas stream on its own.
    vi.spyOn(HTMLVideoElement.prototype, "play").mockResolvedValue();
    const onScan = vi.fn<(input: BarcodeInput) => void>();
    render(<ScannerHarness onScan={onScan} />);

    await openButton.click();
    await camera.grantCamera();
    await expect.poll(() => detections.length, { timeout: 3000 }).toBe(1);
    await cancelButton.click();
    // Resolve during the exit transition, while the scanner is still mounted.
    detections[0].resolve([{ rawValue: "late", format: "qr_code" }]);
    await expect.element(dialog).not.toBeInTheDocument();
    await sleep(AFTER_SCAN_INTERVALS_MS);

    expect(onScan).not.toHaveBeenCalled();
    expect(detections).toHaveLength(1);
    expect(trackState(camera.tracks[0])).toBe("ended");
  });
});
