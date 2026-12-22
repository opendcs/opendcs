import type { ApiTimeSeriesData, ApiTimeSeriesValue } from "opendcs-api";

export type DisplaySeries = {
  id: string;
  name: string;
  units: string;
  color: string;
  readings: Map<number, ApiTimeSeriesValue>;
};

export const timestamp = (time: number) =>
  new Date(time).toISOString().slice(0, 19).replace("T", " ");

export function toDisplaySeries(data: ApiTimeSeriesData[]): DisplaySeries[] {
  return data.map(({ tsid, units, values }, index) => {
    const readings = new Map<number, ApiTimeSeriesValue>();
    for (const sample of values ?? []) {
      const time = sample.sampleTime?.getTime();
      if (time !== undefined && Number.isFinite(time) && !readings.has(time))
        readings.set(
          time,
          Number.isFinite(sample.value) ? sample : { ...sample, value: undefined },
        );
    }
    return {
      id: `${tsid?.key ?? tsid?.uniqueString}-${index}`,
      name: tsid?.uniqueString ?? String(tsid?.key ?? index + 1),
      units: units ?? tsid?.storageUnits ?? "",
      color: `hsl(${210 + index * 137.5} 72% 45%)`,
      readings,
    };
  });
}

export function groupByUnits(series: DisplaySeries[]): Map<string, DisplaySeries[]> {
  const groups = new Map<string, DisplaySeries[]>();
  for (const item of series) {
    const group = groups.get(item.units);
    if (group) group.push(item);
    else groups.set(item.units, [item]);
  }
  return groups;
}
