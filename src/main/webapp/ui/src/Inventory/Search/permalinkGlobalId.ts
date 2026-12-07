import { type GlobalId, globalId } from "@/stores/definitions/BaseRecord";
import type { Permalink, PermalinkType, ResultType } from "@/stores/definitions/Search";

// PermalinkType uses URL-lowercase names; globalId expects camelCase keys
const permalinkTypeToGlobalIdType = {
  sample: "sample",
  container: "container",
  subsample: "subsample",
  sampletemplate: "sampleTemplate",
  instrument: "instrument",
  instrumenttemplate: "instrumentTemplate",
} as const satisfies Record<PermalinkType, Parameters<typeof globalId>[0]["type"]>;

const permalinkTypeToResultType = {
  sample: "SAMPLE",
  container: "CONTAINER",
  subsample: "SUBSAMPLE",
  sampletemplate: "SAMPLE_TEMPLATE",
  instrument: "INSTRUMENT",
  instrumenttemplate: "INSTRUMENT_TEMPLATE",
} as const satisfies Record<PermalinkType, Exclude<ResultType, "ALL">>;

export function permalinkGlobalId(permalink: Permalink): GlobalId {
  return globalId({ type: permalinkTypeToGlobalIdType[permalink.type], id: permalink.id });
}

export function permalinkResultType(permalink: Permalink): Exclude<ResultType, "ALL"> {
  return permalinkTypeToResultType[permalink.type];
}
