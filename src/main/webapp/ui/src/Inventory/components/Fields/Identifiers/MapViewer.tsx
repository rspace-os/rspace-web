import type React from "react";
import { useEffect, useRef, useState } from "react";
import "leaflet/dist/leaflet.css";
import FormControlLabel from "@mui/material/FormControlLabel";
import FormGroup from "@mui/material/FormGroup";
import Grid from "@mui/material/Grid";
import Switch from "@mui/material/Switch";
import { useTheme } from "@mui/material/styles";
import {
  circle,
  map as createMap,
  type LatLngTuple,
  type LayerGroup,
  layerGroup,
  polygon as leafletPolygon,
  rectangle,
  tileLayer,
} from "leaflet";
import { useTranslation } from "react-i18next";
import type { GeoLocationBox, GeoLocationPolygon, PolygonPoint } from "../../../../stores/definitions/GeoLocation";
import { boxComplete, pointComplete } from "../../../../stores/models/GeoLocationModel";

type MapViewerArgs = {
  point: PolygonPoint;
  box: GeoLocationBox;
  polygon: GeoLocationPolygon;
};

/**
 * Displays a map with markers and regions for the point, box, and polygon geo location data.
 * Beneath the map are three switches, coloured to match the respective regions on the map
 * that they toggle. Whilst the information about which coloured region is describing point,
 * box, or polygon, because the user can toggle the regions on and off a colour blind user
 * will still be able to identify which region is which.
 *
 * The map data itself is sourced from open street maps by way of the library, leaflet. It does
 * not appear that open street maps has any usage limits nor restrictions on use for commercial
 * products unlike many of alternatives that were considered such as maptiler.
 */
export default function MapViewer({ point, box, polygon }: MapViewerArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const theme = useTheme();
  const [showPoint, setShowPoint] = useState<boolean>(pointComplete(point));
  const [showBox, setShowBox] = useState<boolean>(boxComplete(box));
  const [showPolygon, setShowPolygon] = useState<boolean>(polygon.isValid);
  const containerRef = useRef<HTMLDivElement>(null);
  const shapesRef = useRef<LayerGroup | null>(null);
  const { eastBoundLongitude, northBoundLatitude, southBoundLatitude, westBoundLongitude } = box;
  const boxToPolygon = [
    {
      latitude: northBoundLatitude,
      longitude: westBoundLongitude,
    },
    {
      latitude: northBoundLatitude,
      longitude: eastBoundLongitude,
    },
    {
      latitude: southBoundLatitude,
      longitude: eastBoundLongitude,
    },
    {
      latitude: southBoundLatitude,
      longitude: westBoundLongitude,
    },
    {
      latitude: northBoundLatitude,
      longitude: westBoundLongitude,
    },
  ];

  /*
   * To center the map as closely as possible on all three parts of the geo location data,
   * we sum their latitudes and longitudes weighted by the number of points. Where no data
   * has yet been set, we default to (0,0)
   */

  let latitudeCenter = 0;
  let latitudeDataPoints = 0;
  if (pointComplete(point)) {
    if (!Number.isNaN(parseFloat(point.pointLatitude))) {
      latitudeCenter += parseFloat(point.pointLatitude);
      latitudeDataPoints++;
    }
  }
  if (boxComplete(box)) {
    if (!Number.isNaN(parseFloat(box.northBoundLatitude)) && !Number.isNaN(parseFloat(box.southBoundLatitude))) {
      latitudeCenter += 0.5 * parseFloat(box.northBoundLatitude) + 0.5 * parseFloat(box.southBoundLatitude);
      latitudeDataPoints++;
    }
  }
  if (polygon.isValid) {
    const sum = polygon
      .mapPoints((polygonPoint) => parseFloat(polygonPoint.pointLatitude))
      .reduce((acc, lat) => acc + lat, 0);
    latitudeCenter += sum * (1 / polygon.length);
    latitudeDataPoints++;
  }
  latitudeCenter /= latitudeDataPoints;
  let longitudeCenter = 0;
  let longitudeDataPoints = 0;
  if (pointComplete(point)) {
    if (!Number.isNaN(parseFloat(point.pointLongitude))) {
      longitudeCenter += parseFloat(point.pointLongitude);
      longitudeDataPoints++;
    }
  }
  if (boxComplete(box)) {
    if (!Number.isNaN(parseFloat(box.eastBoundLongitude)) && !Number.isNaN(parseFloat(box.westBoundLongitude))) {
      longitudeCenter += 0.5 * parseFloat(box.eastBoundLongitude) + 0.5 * parseFloat(box.westBoundLongitude);
      longitudeDataPoints++;
    }
  }
  if (polygon.isValid) {
    const sum = polygon
      .mapPoints((polygonPoint) => parseFloat(polygonPoint.pointLongitude))
      .reduce((acc, lat) => acc + lat, 0);
    longitudeCenter += sum * (1 / polygon.length);
    longitudeDataPoints++;
  }
  longitudeCenter /= longitudeDataPoints;
  // Leaflet takes the centre only when the map is created, so later edits keep the user's pan and zoom.
  useEffect(() => {
    if (!containerRef.current) return;
    const map = createMap(containerRef.current, {
      center: [latitudeCenter || 0, longitudeCenter || 0],
      zoom: 15,
      scrollWheelZoom: false,
    });
    tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
    }).addTo(map);
    shapesRef.current = layerGroup().addTo(map);
    return () => {
      map.remove();
      shapesRef.current = null;
    };
  }, []);

  // No dependency list: the shapes are redrawn after every render so they always match the latest props.
  useEffect(() => {
    const shapes = shapesRef.current;
    if (!shapes) return;
    shapes.clearLayers();
    if (showPoint) {
      circle([parseFloat(point.pointLatitude), parseFloat(point.pointLongitude)], {
        fillColor: theme.palette.primary.main,
        fillOpacity: 1.0,
        stroke: false,
        radius: 50,
      }).addTo(shapes);
    }
    if (showBox) {
      rectangle(
        boxToPolygon.map(({ latitude, longitude }): LatLngTuple => [parseFloat(latitude), parseFloat(longitude)]),
        {
          color: theme.palette.secondary.main,
          fillOpacity: 0.5,
          stroke: false,
        },
      ).addTo(shapes);
    }
    if (showPolygon) {
      /*
       * Note that this code assumes that the region described by the polygon is the one that it
       * encloses. If `geoLocation.geoLocationInPolygonPoint` is outside the enclosed region
       * then the polygon is actually describing the region on the outside but the map will not
       * show this.
       */
      leafletPolygon(
        polygon.mapPoints(
          ({ pointLatitude: lat, pointLongitude: long }): LatLngTuple => [parseFloat(lat), parseFloat(long)],
        ),
        {
          color: theme.palette.tertiary.main,
          fillOpacity: 0.5,
          stroke: false,
        },
      ).addTo(shapes);
    }
  });

  return (
    <>
      <div ref={containerRef} style={{ height: "200px" }} />
      <FormGroup>
        <Grid
          container
          direction="row"
          spacing={2}
          sx={{
            px: 2,
          }}
        >
          <Grid>
            <FormControlLabel
              control={
                <Switch
                  color="primary"
                  checked={showPoint}
                  disabled={!pointComplete(point)}
                  onChange={() => setShowPoint(!showPoint)}
                  slotProps={{
                    input: {
                      "aria-label": t("fields.identifiers.geoLocationField.map.showPointLabel"),
                    },
                  }}
                />
              }
              label={t("fields.identifiers.geoLocationField.point.title")}
            />
          </Grid>
          <Grid>
            <FormControlLabel
              control={
                <Switch
                  color="secondary"
                  checked={showBox}
                  disabled={!boxComplete(box)}
                  onChange={() => setShowBox(!showBox)}
                  slotProps={{
                    input: {
                      "aria-label": t("fields.identifiers.geoLocationField.map.showBoxLabel"),
                    },
                  }}
                />
              }
              label={t("fields.identifiers.geoLocationField.box.title")}
            />
          </Grid>
          <Grid>
            <FormControlLabel
              control={
                <Switch
                  color="tertiary"
                  checked={showPolygon}
                  disabled={!polygon.isValid}
                  onChange={() => setShowPolygon(!showPolygon)}
                  slotProps={{
                    input: {
                      "aria-label": t("fields.identifiers.geoLocationField.map.showPolygonLabel"),
                    },
                  }}
                />
              }
              label={t("fields.identifiers.geoLocationField.polygon.title")}
            />
          </Grid>
        </Grid>
      </FormGroup>
    </>
  );
}
