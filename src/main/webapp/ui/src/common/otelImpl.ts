// Keep this behind the dynamic import in ./otel so disabled telemetry loads no SDK code.

import {
  type Attributes,
  type Context,
  context,
  createContextKey,
  metrics,
  propagation,
  type Span,
  type TextMapSetter,
  TraceFlags,
  trace,
} from "@opentelemetry/api";
import { ZoneContextManager } from "@opentelemetry/context-zone";
import { W3CTraceContextPropagator } from "@opentelemetry/core";
import { AggregationTemporalityPreference, OTLPMetricExporter } from "@opentelemetry/exporter-metrics-otlp-http";
import { OTLPTraceExporter } from "@opentelemetry/exporter-trace-otlp-http";
import { registerInstrumentations } from "@opentelemetry/instrumentation";
import { DocumentLoadInstrumentation } from "@opentelemetry/instrumentation-document-load";
import { FetchInstrumentation } from "@opentelemetry/instrumentation-fetch";
import { XMLHttpRequestInstrumentation } from "@opentelemetry/instrumentation-xml-http-request";
import { resourceFromAttributes } from "@opentelemetry/resources";
import { MeterProvider, PeriodicExportingMetricReader } from "@opentelemetry/sdk-metrics";
import {
  BatchSpanProcessor,
  ParentBasedSampler,
  TraceIdRatioBasedSampler,
  TracerProvider,
} from "@opentelemetry/sdk-trace";
import { ATTR_SERVICE_NAME } from "@opentelemetry/semantic-conventions";
import { type Metric, onCLS, onINP, onLCP } from "web-vitals";
import type { OtelWebConfig, UiTraceContext } from "./otel";

const OTLP_EXPORT_URLS = /\/otlp\/v1\//;

const METRIC_EXPORT_INTERVAL_MILLIS = 30_000;

// Browsers send a request after the page is hidden only with `keepalive`, and the exporter uses
// it only while in-flight bodies total under 60 KB. A full-timing HTTP span serialises to about
// 1.7 kB of JSON, so a batch stays under that budget, and exporting every second keeps little
// queued for the flush on page hide.
export const MAX_SPANS_PER_EXPORT = 32;
export const TRACE_EXPORT_DELAY_MILLIS = 1000;

// Bucket edges include each metric's good / needs-improvement / poor thresholds.
const WEB_VITAL_BUCKETS = {
  LCP: [250, 500, 1000, 1500, 2000, 2500, 3000, 4000, 5000, 7500, 10_000, 20_000],
  INP: [25, 50, 100, 150, 200, 300, 400, 500, 750, 1000, 2000, 5000],
  CLS: [0, 0.01, 0.025, 0.05, 0.075, 0.1, 0.15, 0.2, 0.25, 0.3, 0.4, 0.5, 1],
} as const;

const UI_TRACE_CONTEXT = createContextKey("rspace.ui.trace-context");

let uiPage: string | undefined;

export const MALFORMED_URL_SENTINEL = "about:invalid";

// Link-only shared documents and notebooks carry their access key in the path.
const PUBLIC_LINK_PATH = /(\/public\/publishedView\/(?:document|notebook)\/)[^/]+/;

export function sanitizeUrl(value: string): string {
  try {
    const url = new URL(value, window.location.origin);
    if (url.protocol !== "http:" && url.protocol !== "https:") return MALFORMED_URL_SENTINEL;
    return `${url.origin}${url.pathname.replace(PUBLIC_LINK_PATH, "$1{publicLink}")}`;
  } catch {
    return MALFORMED_URL_SENTINEL;
  }
}

type SpanWithAttributes = Span & { attributes?: Attributes };

export function sanitizeSpanUrlAttributes(span: Span, fallbackUrl?: string): void {
  const attributes = (span as SpanWithAttributes).attributes;
  const rawUrl = attributes?.["url.full"] ?? attributes?.["http.url"] ?? fallbackUrl;
  if (typeof rawUrl !== "string") return;
  const sanitizedUrl = sanitizeUrl(rawUrl);
  if (attributes?.["url.full"] !== undefined) span.setAttribute("url.full", sanitizedUrl);
  if (attributes?.["http.url"] !== undefined) span.setAttribute("http.url", sanitizedUrl);
}

// An unsampled traceparent makes the Java agent's parent-based sampler drop the server span, so
// requests whose browser span was dropped carry no context and Java samples them itself.
export class SampledTraceContextPropagator extends W3CTraceContextPropagator {
  override inject(ctx: Context, carrier: unknown, setter: TextMapSetter): void {
    const spanContext = trace.getSpanContext(ctx);
    if (spanContext && (spanContext.traceFlags & TraceFlags.SAMPLED) === 0) return;
    super.inject(ctx, carrier, setter);
  }
}

export function setUiPage(page: string): void {
  uiPage = page;
}

export function runWithUiTraceContext<T>(traceContext: UiTraceContext, callback: () => T): T {
  return context.with(context.active().setValue(UI_TRACE_CONTEXT, traceContext), callback);
}

function annotateRequestSpan(span: Span): void {
  const traceContext = context.active().getValue(UI_TRACE_CONTEXT) as UiTraceContext | undefined;
  const page = traceContext?.page ?? uiPage;
  if (page) span.setAttribute("rspace.ui.page", page);
  if (traceContext?.reactIsland) {
    span.setAttribute("rspace.react.island", traceContext.reactIsland);
  }
}

function sanitizeAndAnnotateRequestSpan(span: Span): void {
  sanitizeSpanUrlAttributes(span);
  annotateRequestSpan(span);
}

export function webVitalAttributes(): Attributes {
  return uiPage ? { "rspace.ui.page": uiPage } : {};
}

export function startOtel(config: OtelWebConfig): void {
  const resource = resourceFromAttributes({
    [ATTR_SERVICE_NAME]: "rspace-frontend",
  });

  const tracerProvider = new TracerProvider({
    resource,
    sampler: new ParentBasedSampler({
      root: new TraceIdRatioBasedSampler(config.traceSamplingRatio),
    }),
    spanProcessors: [
      new BatchSpanProcessor({
        exporter: new OTLPTraceExporter({ url: config.tracesUrl }),
        maxExportBatchSize: MAX_SPANS_PER_EXPORT,
        scheduledDelayMillis: TRACE_EXPORT_DELAY_MILLIS,
      }),
    ],
  });
  // SDK 3.x providers have no register(); install the globals it used to set.
  context.setGlobalContextManager(new ZoneContextManager().enable());
  propagation.setGlobalPropagator(new SampledTraceContextPropagator());
  trace.setGlobalTracerProvider(tracerProvider);

  const meterProvider = new MeterProvider({
    resource,
    readers: [
      new PeriodicExportingMetricReader({
        exporter: new OTLPMetricExporter({
          url: config.metricsUrl,
          // Elastic does not support cumulative histograms.
          temporalityPreference: AggregationTemporalityPreference.DELTA,
        }),
        exportIntervalMillis: METRIC_EXPORT_INTERVAL_MILLIS,
      }),
    ],
  });
  metrics.setGlobalMeterProvider(meterProvider);

  registerInstrumentations({
    tracerProvider,
    meterProvider,
    instrumentations: [
      new DocumentLoadInstrumentation({
        applyCustomAttributesOnSpan: {
          documentLoad: (span) => sanitizeSpanUrlAttributes(span, window.location.href),
          documentFetch: (span) => sanitizeSpanUrlAttributes(span, window.location.href),
          resourceFetch: (span, resource) => sanitizeSpanUrlAttributes(span, resource.name),
        },
      }),
      new FetchInstrumentation({
        ignoreUrls: [OTLP_EXPORT_URLS],
        requestHook: sanitizeAndAnnotateRequestSpan,
        applyCustomAttributesOnSpan: (span) => sanitizeSpanUrlAttributes(span),
      }),
      new XMLHttpRequestInstrumentation({
        ignoreUrls: [OTLP_EXPORT_URLS],
        applyCustomAttributesOnSpan: sanitizeAndAnnotateRequestSpan,
      }),
    ],
  });

  reportWebVitals(meterProvider);

  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "hidden") {
      void tracerProvider.forceFlush().catch((error) => console.warn("Failed to flush OpenTelemetry traces", error));
      void meterProvider.forceFlush().catch((error) => console.warn("Failed to flush OpenTelemetry metrics", error));
    }
  });
}

function reportWebVitals(meterProvider: MeterProvider): void {
  const meter = meterProvider.getMeter("rspace.web-vitals");
  const histograms = {
    LCP: meter.createHistogram("rspace.web_vitals.lcp", {
      description: "Largest Contentful Paint",
      unit: "ms",
      advice: { explicitBucketBoundaries: [...WEB_VITAL_BUCKETS.LCP] },
    }),
    INP: meter.createHistogram("rspace.web_vitals.inp", {
      description: "Interaction to Next Paint",
      unit: "ms",
      advice: { explicitBucketBoundaries: [...WEB_VITAL_BUCKETS.INP] },
    }),
    CLS: meter.createHistogram("rspace.web_vitals.cls", {
      description: "Cumulative Layout Shift",
      unit: "1",
      advice: { explicitBucketBoundaries: [...WEB_VITAL_BUCKETS.CLS] },
    }),
  };
  const record = (metric: Metric) => {
    histograms[metric.name as keyof typeof histograms]?.record(metric.value, {
      "web_vital.rating": metric.rating,
      ...webVitalAttributes(),
    });
  };
  onLCP(record);
  onINP(record);
  onCLS(record);
}
