import type { ApiTimeSeriesData, ApiTimeSeriesIdentifier } from "opendcs-api";

/** The Results event of a manual computation run. */
export interface CompResults {
  tsIds: ApiTimeSeriesIdentifier[];
  startTime: string;
  endTime: string;
  /**
   * The computed values, delivered with the result. A manual run deliberately writes nothing
   * to the database -- the operator reviews these numbers and decides -- so this is the only
   * place the run's output exists, and there is nothing to read back from /tsdata.
   */
  data: ApiTimeSeriesData[];
  /** The input values the run read, so each computed value can be compared with them. */
  inputs: ApiTimeSeriesData[];
}

/** What the server sends: times as ISO strings, and null for a missing value. */
interface RawSeries extends Omit<ApiTimeSeriesData, "values"> {
  values?: {
    sampleTime: string;
    value: number | null;
    flags?: number;
    flagsDisplay?: string | null;
  }[];
}

interface RawCompResults extends Omit<CompResults, "data" | "inputs"> {
  data?: RawSeries[];
  inputs?: RawSeries[];
}

const toSeries = (raw: RawSeries): ApiTimeSeriesData => ({
  ...raw,
  values: raw.values?.map((v) => ({
    ...v,
    sampleTime: new Date(v.sampleTime),
    value: v.value ?? undefined,
    flagsDisplay: v.flagsDisplay ?? undefined,
  })),
});

/**
 * Reads the event's JSON into the shapes the generated client would have produced. The event
 * stream bypasses that client, so nothing else converts it.
 */
export const parseCompResults = (json: string): CompResults => {
  const raw = JSON.parse(json) as RawCompResults;
  return {
    ...raw,
    data: (raw.data ?? []).map(toSeries),
    inputs: (raw.inputs ?? []).map(toSeries),
  };
};

export const hasValues = (series: ApiTimeSeriesData[]): boolean =>
  series.some((ts) => (ts.values?.length ?? 0) > 0);
