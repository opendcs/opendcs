import type { ApiTimeSeriesValue } from "opendcs-api";
import { useTranslation } from "react-i18next";
import { timestamp, type DisplaySeries } from "./timeSeriesUtils";

function DateTimeCell({ time, localTime }: { time: number; localTime: boolean }) {
  return <>{localTime ? new Date(time).toLocaleString() : timestamp(time)}</>;
}

function ValueCell({ sample }: { sample?: ApiTimeSeriesValue }) {
  if (!sample) return <>—</>;
  const flags = sample.flagsDisplay?.trim();
  return (
    <>
      {sample.value ?? "—"}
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
}

interface TimeSeriesTableProps {
  series: DisplaySeries[];
  maxHeight?: string;
  localTime?: boolean;
}

export function TimeSeriesTable({
  series,
  maxHeight = "65vh",
  localTime = false,
}: TimeSeriesTableProps) {
  const [t] = useTranslation();
  const times = [...new Set(series.flatMap((s) => Array.from(s.readings.keys())))].sort(
    (a, b) => a - b,
  );
  return (
    <div className="overflow-auto" style={{ maxHeight }}>
      <table className="table table-sm table-striped text-end">
        <thead className="sticky-top">
          <tr>
            <th className="text-start">
              {t("date_time")}
              {!localTime && " (UTC)"}
            </th>
            {series.map((s) => (
              <th key={s.id} className="text-break" style={{ minWidth: "9rem" }}>
                <span style={{ color: s.color }}>● </span>
                {s.name} {s.units && "(" + s.units + ")"}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {times.map((time) => (
            <tr key={time}>
              <td className="text-start text-nowrap">
                <DateTimeCell time={time} localTime={localTime} />
              </td>
              {series.map((s) => (
                <td key={s.id}>
                  <ValueCell sample={s.readings.get(time)} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
