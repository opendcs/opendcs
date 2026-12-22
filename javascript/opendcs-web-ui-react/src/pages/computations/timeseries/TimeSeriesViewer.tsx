import type { ApiTimeSeriesIdentifier } from "opendcs-api";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { formatAbsolute, inputValueToDate } from "../../../components/controls/idTime";
import { useTimeSeriesData } from "../../../queries/timeSeries";
import { TimeSeriesPlot } from "./TimeSeriesPlot";
import { groupByUnits, toDisplaySeries } from "./timeSeriesUtils";
import { TimeSeriesTable } from "./TimeSeriesTable";

export interface TimeSeriesViewerProps {
  identifiers: ApiTimeSeriesIdentifier[];
  initialDateRange?: { start: Date; end: Date };
}

const inputTime = (date: Date) =>
  Number.isFinite(date.getTime()) ? date.toISOString().slice(0, 19) : "";

export function TimeSeriesViewer({
  identifiers,
  initialDateRange,
}: TimeSeriesViewerProps) {
  const [t] = useTranslation("timeseries");
  const [range, setRange] = useState(() => {
    const end = initialDateRange?.end ?? new Date();
    return {
      start: inputTime(
        initialDateRange?.start ?? new Date(end.getTime() - 7 * 86400000),
      ),
      end: inputTime(end),
    };
  });
  const [draft, setDraft] = useState(range);
  const from = inputValueToDate(draft.start);
  const to = inputValueToDate(draft.end);
  const invalid = !from || !to || from >= to;
  const start = inputValueToDate(range.start);
  const end = inputValueToDate(range.end);
  return (
    <>
      <form
        className="d-flex gap-3 align-items-end flex-wrap my-3"
        onSubmit={(event) => {
          event.preventDefault();
          if (!invalid) setRange(draft);
        }}
      >
        {(["start", "end"] as const).map((field) => (
          <label key={field}>
            {t(field)}
            <input
              className="form-control"
              type="datetime-local"
              step="1"
              required
              value={draft[field]}
              onChange={(e) => setDraft({ ...draft, [field]: e.target.value })}
            />
          </label>
        ))}
        <button className="btn btn-primary" disabled={invalid}>
          {t("apply")}
        </button>
        {invalid && <span role="alert">{t("range")}</span>}
      </form>
      {start && end && start < end && (
        <Results identifiers={identifiers} start={start} end={end} />
      )}
    </>
  );
}

function Results({
  identifiers,
  start,
  end,
}: {
  identifiers: ApiTimeSeriesIdentifier[];
  start: Date;
  end: Date;
}) {
  const [t] = useTranslation(["timeseries", "translation"]);
  const { data, errors, isLoading } = useTimeSeriesData(
    identifiers,
    formatAbsolute(start),
    formatAbsolute(end),
  );
  if (isLoading) return <p>{t("translation:loading_short")}</p>;

  const series = toDisplaySeries(data);
  const groups = groupByUnits(series);
  return (
    <>
      {errors.map((name) => (
        <p role="alert" key={name}>
          {name} — {t("error")}
        </p>
      ))}
      {series.length > 0 && (
        <div className="row g-3">
          <div className="col-lg-7">
            {Array.from(groups, ([unit, items]) => (
              <TimeSeriesPlot
                key={unit}
                series={items}
                start={start.getTime()}
                end={end.getTime()}
              />
            ))}
          </div>
          <div className="col-lg-5">
            <TimeSeriesTable series={series} />
          </div>
        </div>
      )}
    </>
  );
}
