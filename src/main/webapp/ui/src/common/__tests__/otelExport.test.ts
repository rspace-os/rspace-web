import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import { trace } from "@opentelemetry/api";
import type { ResourceMetrics } from "@opentelemetry/sdk-metrics";
import { afterAll, beforeAll, expect, test, vi } from "vitest";
import type { Metric } from "web-vitals";

const { exportedMetrics, webVitalCallbacks } = vi.hoisted(() => ({
  exportedMetrics: [] as ResourceMetrics[],
  webVitalCallbacks: {} as Record<string, (metric: Metric) => void>,
}));
vi.mock("@opentelemetry/exporter-metrics-otlp-http", async (original) => ({
  ...(await original<typeof import("@opentelemetry/exporter-metrics-otlp-http")>()),
  OTLPMetricExporter: class {
    export(metrics: ResourceMetrics, done: (result: { code: number }) => void) {
      exportedMetrics.push(metrics);
      done({ code: 0 });
    }
    forceFlush() {
      return Promise.resolve();
    }
    shutdown() {
      return Promise.resolve();
    }
  },
}));
const disabledInstrumentation = class {
  getConfig() {
    return { enabled: false };
  }
  setTracerProvider() {}
  setMeterProvider() {}
  enable() {}
  disable() {}
};
vi.mock("@opentelemetry/instrumentation-document-load", () => ({
  DocumentLoadInstrumentation: disabledInstrumentation,
}));
vi.mock("@opentelemetry/instrumentation-fetch", () => ({ FetchInstrumentation: disabledInstrumentation }));
vi.mock("@opentelemetry/instrumentation-xml-http-request", () => ({
  XMLHttpRequestInstrumentation: disabledInstrumentation,
}));
vi.mock("web-vitals", () => ({
  onLCP: (callback: (metric: Metric) => void) => {
    webVitalCallbacks.LCP = callback;
  },
  onINP: (callback: (metric: Metric) => void) => {
    webVitalCallbacks.INP = callback;
  },
  onCLS: (callback: (metric: Metric) => void) => {
    webVitalCallbacks.CLS = callback;
  },
}));

const { startOtel, MAX_SPANS_PER_EXPORT } = await import("../otelImpl");

// The fetch exporter's budget for in-flight keepalive bodies.
const KEEPALIVE_BODY_BUDGET_BYTES = 61_440;

// The Node exporter sends through its own HTTP agent, which MSW does not intercept, so a local
// server receives the trace exports.
const traceBodySizes: number[] = [];
const collector = createServer((request, response) => {
  let size = 0;
  request.on("data", (chunk: Buffer) => {
    size += chunk.length;
  });
  request.on("end", () => {
    traceBodySizes.push(size);
    response.writeHead(200, { "Content-Type": "application/json" }).end("{}");
  });
});

beforeAll(async () => {
  await new Promise<void>((resolve) => collector.listen(0, "127.0.0.1", resolve));
  const { port } = collector.address() as AddressInfo;
  startOtel({
    tracesUrl: `http://127.0.0.1:${port}/otlp/v1/traces`,
    metricsUrl: `${window.location.origin}/otlp/v1/metrics`,
    traceSamplingRatio: 1,
  });
});

afterAll(() => {
  collector.close();
});

function hidePage(): void {
  Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true });
  document.dispatchEvent(new Event("visibilitychange"));
}

function recordRequestSpans(count: number): void {
  const tracer = trace.getTracer("otel-export-test");
  for (let i = 0; i < count; i++) {
    const span = tracer.startSpan("HTTP GET", {
      attributes: {
        "http.request.method": "GET",
        "url.full": `${window.location.origin}/api/inventory/v1/samples/${i}/subSamples/attachments/${"x".repeat(80)}`,
        "http.response.status_code": 200,
        "http.response_content_length": 12_345,
        "rspace.ui.page": "inventory",
        "rspace.react.island": "inventory-search",
      },
    });
    for (const event of [
      "fetchStart",
      "domainLookupStart",
      "domainLookupEnd",
      "connectStart",
      "connectEnd",
      "requestStart",
      "responseStart",
      "responseEnd",
    ]) {
      span.addEvent(event);
    }
    span.end();
  }
}

test("request spans are exported within about a second, before any page hide", async () => {
  recordRequestSpans(3);

  await vi.waitFor(() => expect(traceBodySizes).toHaveLength(1), { timeout: 2500 });
});

test("a burst of request spans is exported in bodies that fit the keepalive budget", async () => {
  traceBodySizes.length = 0;
  recordRequestSpans(4 * MAX_SPANS_PER_EXPORT);

  hidePage();

  await vi.waitFor(() => expect(traceBodySizes.length).toBeGreaterThanOrEqual(4));
  for (const size of traceBodySizes) expect(size).toBeLessThanOrEqual(KEEPALIVE_BODY_BUDGET_BYTES);
});

test("CLS values within one rating land in separate histogram buckets", async () => {
  for (const value of [0.11, 0.18, 0.24]) {
    webVitalCallbacks.CLS({ name: "CLS", value, rating: "needs-improvement" } as Metric);
  }
  exportedMetrics.length = 0;

  hidePage();

  await vi.waitFor(() => expect(exportedMetrics).not.toHaveLength(0));
  const cls = exportedMetrics
    .flatMap((resourceMetrics) => resourceMetrics.scopeMetrics)
    .flatMap((scopeMetrics) => scopeMetrics.metrics)
    .find((metric) => metric.descriptor.name === "rspace.web_vitals.cls");
  const point = cls?.dataPoints[0]?.value as { buckets: { counts: number[] } } | undefined;
  expect(point?.buckets.counts.filter((count) => count > 0)).toEqual([1, 1, 1]);
});
