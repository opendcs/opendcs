import { useMemo } from "react";
import { Table } from "react-bootstrap";
import { useTranslation } from "react-i18next";
import type { ApiTimeSeriesData, ApiTimeSeriesValue } from "opendcs-api";

/** A time series and the name its column is shown under. */
export interface NamedTimeSeries {
  displayName: string;
  data: ApiTimeSeriesData;
}

/** One table column: a series' values indexed by sample time. */
interface SeriesColumn {
  key: string;
  label: string;
  byTime: Map<number, ApiTimeSeriesValue>;
}

/**
 * The units the values are in, which can differ from the units the series is stored in. The
 * server sends "unknown" when it has none.
 */
const unitsOf = (ts: ApiTimeSeriesData): string | undefined =>
  ts.units && ts.units.toLowerCase() !== "unknown" ? ts.units : ts.tsid?.storageUnits;

const toColumn = (
  { displayName, data }: NamedTimeSeries,
  position: number,
): SeriesColumn => {
  const byTime = new Map<number, ApiTimeSeriesValue>();
  data.values?.forEach((v) => {
    if (v.sampleTime) byTime.set(v.sampleTime.getTime(), v);
  });
  const units = unitsOf(data);
  return {
    key: `${position}:${displayName}`,
    label: units ? `${displayName} (${units})` : displayName,
    byTime,
  };
};

/** Every timestamp in any column, sorted, so each time slice gets one row. */
const pivotTimes = (columns: SeriesColumn[]): number[] =>
  Array.from(new Set(columns.flatMap((c) => [...c.byTime.keys()]))).sort(
    (a, b) => a - b,
  );

/**
 * One value, with its quality flags when the value carries any. The flag encoding is
 * database specific, so the server sends the rendered form.
 */
const ValueCell: React.FC<{ sample?: ApiTimeSeriesValue }> = ({ sample }) => {
  if (sample?.value === undefined) return <>–</>;
  const flags = sample.flagsDisplay?.trim();
  return (
    <>
      {String(sample.value)}
      {flags ? (
        <span
          className="badge bg-warning text-dark ms-1"
          title={`flags: ${sample.flags ?? 0}`}
        >
          {flags}
        </span>
      ) : null}
    </>
  );
};

/** Time series side by side in the order given, one row per time slice. */
export const TimeSeriesTable: React.FC<{ series: NamedTimeSeries[] }> = ({
  series,
}) => {
  const { t } = useTranslation();
  const columns = useMemo(() => series.map(toColumn), [series]);
  const times = useMemo(() => pivotTimes(columns), [columns]);

  return (
    <div className="time-series-table">
      <Table
        size="sm"
        bordered
        hover
        className="font-monospace mb-0"
        style={{ fontSize: "0.8rem" }}
      >
        <thead className="table-dark sticky-top">
          <tr>
            <th className="time-series-table-time">{t("translation:date_time")}</th>
            {columns.map((c) => (
              <th key={c.key}>{c.label}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {times.map((ms) => (
            <tr key={ms}>
              <td className="time-series-table-time text-nowrap">
                {new Date(ms).toLocaleString()}
              </td>
              {columns.map((c) => (
                <td key={c.key}>
                  <ValueCell sample={c.byTime.get(ms)} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </Table>
    </div>
  );
};
