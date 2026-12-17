import { ThemeProvider } from "@mui/material/styles";
import type React from "react";
import type { GeoLocationBox, PolygonPoint } from "../../../../stores/definitions/GeoLocation";
import { GeoLocationPolygonModel } from "../../../../stores/models/GeoLocationModel";
import materialTheme from "../../../../theme";
import MapViewer from "./MapViewer";

const point: PolygonPoint = { pointLatitude: "55.9500", pointLongitude: "-3.1900" };

const box: GeoLocationBox = {
  northBoundLatitude: "55.9510",
  southBoundLatitude: "55.9490",
  westBoundLongitude: "-3.1920",
  eastBoundLongitude: "-3.1880",
};

const polygonPoints = (): Array<{ polygonPoint: PolygonPoint }> =>
  [
    ["55.9495", "-3.1895"],
    ["55.9505", "-3.1895"],
    ["55.9500", "-3.1905"],
    ["55.9495", "-3.1895"],
  ].map(([pointLatitude, pointLongitude]) => ({ polygonPoint: { pointLatitude, pointLongitude } }));

const emptyBox: GeoLocationBox = {
  northBoundLatitude: "",
  southBoundLatitude: "",
  westBoundLongitude: "",
  eastBoundLongitude: "",
};

const emptyPolygonPoints = (): Array<{ polygonPoint: PolygonPoint }> =>
  Array.from({ length: 4 }, () => ({ polygonPoint: { pointLatitude: "", pointLongitude: "" } }));

export function MapViewerWithAllShapes(): React.ReactNode {
  return (
    <ThemeProvider theme={materialTheme}>
      <MapViewer point={point} box={box} polygon={new GeoLocationPolygonModel(polygonPoints())} />
    </ThemeProvider>
  );
}

export function MapViewerWithPointOnly(): React.ReactNode {
  return (
    <ThemeProvider theme={materialTheme}>
      <MapViewer point={point} box={emptyBox} polygon={new GeoLocationPolygonModel(emptyPolygonPoints())} />
    </ThemeProvider>
  );
}
