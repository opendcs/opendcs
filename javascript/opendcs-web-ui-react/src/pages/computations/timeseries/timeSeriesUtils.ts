import type { ApiTimeSeriesData, ApiTimeSeriesValue } from "opendcs-api";

export type DisplaySeries = {
  id: string;
  name: string;
  units: string;
  color: string;
  readings: Map<number, ApiTimeSeriesValue>;
};

export function hasReadings(data: ApiTimeSeriesData[] = []) {
  return data.some((ts) => (ts.values?.length ?? 0) > 0);
}

export function parseSampleTime(key: string, value: unknown) {
  return key === "sampleTime" && typeof value === "string" ? new Date(value) : value;
}

export const timestamp = (time: number) =>
  new Date(time).toISOString().slice(0, 19).replace("T", " ");

export function toDisplaySeries(
  data: ApiTimeSeriesData[],
  fallbackName: (index: number) => string = (index) => `#${index + 1}`,
): DisplaySeries[] {
  return data.map(({ tsid, units, values }, index) => {
    const readings = new Map<number, ApiTimeSeriesValue>();
    for (const sample of values ?? []) {
      const time = sample.sampleTime?.getTime();
      if (time === undefined || !Number.isFinite(time) || readings.has(time)) continue;

      const hasValidValue = Number.isFinite(sample.value);
      const reading = hasValidValue ? sample : { ...sample, value: undefined };
      readings.set(time, reading);
    }
    return {
      id: `${tsid?.key ?? tsid?.uniqueString}-${index}`,
      name: tsid?.uniqueString || fallbackName(index),
      units: units ?? tsid?.storageUnits ?? "",
      color: `hsl(${210 + index * 137.5} 72% 45%)`,
      readings,
    };
  });
}
