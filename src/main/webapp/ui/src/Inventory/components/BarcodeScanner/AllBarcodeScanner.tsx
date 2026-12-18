import Alert from "@mui/material/Alert";
import type React from "react";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { mkAlert } from "../../../stores/contexts/Alert";
import useStores from "../../../stores/use-stores";
import type { Barcode, BarcodeFormat } from "../../../util/barcode";
import BarcodeScannerSkeleton, { type BarcodeInput } from "./BarcodeScannerSkeleton";

// scan once per second
export const SCAN_INTERVAL = 1000;

const supportedFormats: Array<BarcodeFormat> = [
  "aztec",
  "code_128",
  "code_39",
  "code_93",
  "codabar",
  "data_matrix",
  "ean_13",
  "ean_8",
  "itf",
  "pdf417",
  "qr_code",
  "upc_a",
  "upc_e",
];

interface BarcodeDetector {
  detect(input: HTMLVideoElement): Promise<Array<Barcode>>;
}

interface BarcodeDetectorConstructor {
  new ({ formats }: { formats: Array<BarcodeFormat> }): BarcodeDetector;
}

declare global {
  interface Window {
    BarcodeDetector: BarcodeDetectorConstructor;
  }
}

type AllBarcodeScannerArgs = {
  open: boolean;
  onClose: () => void;
  onScan: (scannedBarcodeInput: BarcodeInput) => void;
  cameraErrorMessage?: string;
};

export default function AllBarcodeScanner({
  open,
  onClose,
  onScan,
  cameraErrorMessage,
}: AllBarcodeScannerArgs): React.ReactNode {
  const { uiStore } = useStores();
  const { t } = useTranslation("inventory");

  const [loading, setLoading] = useState<boolean>(true);
  const [barcode, setBarcode] = useState<BarcodeInput | null>(null);
  const [error, setError] = useState(false);

  const videoElem = useRef<HTMLVideoElement | null>(null);

  useEffect(() => {
    const videoEl = videoElem.current;
    if (!open || !videoEl) return;
    let cancelled = false;
    let detectionInterval: number | undefined;
    let stream: MediaStream | undefined;

    function stopStream(s: MediaStream | undefined) {
      s?.getTracks().forEach((track) => {
        track.stop();
      });
    }

    async function startScanner(el: HTMLVideoElement) {
      try {
        /* check for API support in browser, init browser's BarcodeDetector */
        const barcodeDetector =
          "BarcodeDetector" in window ? new window.BarcodeDetector({ formats: supportedFormats }) : null;

        /* start video detector / stream */
        const newStream = await navigator.mediaDevices?.getUserMedia({
          video: {
            facingMode: { ideal: "environment" },
          },
          audio: false,
        });
        if (cancelled) {
          stopStream(newStream);
          return;
        }
        stream = newStream;
        /* assign stream as media source object */
        el.srcObject = newStream;
        await el.play();
        if (cancelled) return;

        /* check (browser) support (also done in parent conditional) */
        if (!barcodeDetector) throw new Error("Barcode Detector API not supported");
        detectionInterval = window.setInterval(() => {
          if (cancelled) return;
          void (async () => {
            let barcodes: Array<Barcode>;
            try {
              barcodes = await barcodeDetector.detect(el);
            } catch {
              return;
            }
            if (cancelled || barcodes.length <= 0) return;
            const { format, rawValue } = barcodes[0];
            setBarcode({ format, rawValue });
          })();
        }, SCAN_INTERVAL);
      } catch (e) {
        if (cancelled) return;
        if (e instanceof Error)
          uiStore.addAlert(
            mkAlert({
              title: t("barcodeScanner.startError.title"),
              message: e instanceof DOMException ? t("barcodeScanner.startError.cameraPermission") : e.message,
              variant: "error",
              isInfinite: true,
            }),
          );
        setError(true);
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    void startScanner(videoEl);
    return () => {
      cancelled = true;
      clearInterval(detectionInterval);
      stopStream(stream);
    };
  }, [open]);

  return (
    <BarcodeScannerSkeleton
      onClose={onClose}
      onScan={onScan}
      beforeScanHelpText={t("barcodeScanner.supportedFormats.all")}
      videoElem={videoElem}
      barcode={barcode}
      loading={loading}
      warning={
        error
          ? !loading && <Alert severity="warning">{cameraErrorMessage ?? t("barcodeScanner.cameraError")}</Alert>
          : null
      }
      error={error}
    />
  );
}
