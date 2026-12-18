import Alert from "@mui/material/Alert";
import QrScanner from "qr-scanner";
import type React from "react";
import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { mkAlert } from "../../../stores/contexts/Alert";
import useStores from "../../../stores/use-stores";
import BarcodeScannerSkeleton, { type BarcodeInput } from "./BarcodeScannerSkeleton";

type QrCodeScannerArgs = {
  open: boolean;
  onClose: () => void;
  onScan: (scannedBarcodeInput: BarcodeInput) => void;
  cameraErrorMessage?: string;
};

export default function QrCodeScanner({
  open,
  onClose,
  onScan,
  cameraErrorMessage,
}: QrCodeScannerArgs): React.ReactNode {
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
    let qrScanner: QrScanner | undefined;

    async function startScanner(el: HTMLVideoElement) {
      try {
        /*
         * Construct one microtask later so a StrictMode effect replay cancels
         * this run before it creates a scanner: qr-scanner stops the element's
         * stream 300ms after destroy(), which would stop the replay's camera.
         */
        await Promise.resolve();
        if (cancelled) return;
        qrScanner = new QrScanner(
          el,
          (result) => {
            if (!cancelled) setBarcode({ format: "qr_code", rawValue: result.data });
          },
          {
            onDecodeError: () => {},
          },
        );
        await qrScanner.start();
      } catch (e) {
        if (cancelled) return;
        if (typeof e === "string")
          uiStore.addAlert(
            mkAlert({
              title: t("barcodeScanner.startError.title"),
              message: e === "Camera not found." ? t("barcodeScanner.startError.cameraReset") : e,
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
      qrScanner?.destroy();
    };
  }, [open]);

  return (
    <BarcodeScannerSkeleton
      onClose={onClose}
      onScan={onScan}
      beforeScanHelpText={t("barcodeScanner.supportedFormats.qr")}
      videoElem={videoElem}
      barcode={barcode}
      loading={loading}
      warning={
        !loading &&
        (error || !barcode?.rawValue) && (
          <Alert severity="warning">
            {error ? (cameraErrorMessage ?? t("barcodeScanner.cameraError")) : t("barcodeScanner.otherFormats")}
          </Alert>
        )
      }
      error={error}
    />
  );
}
