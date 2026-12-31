import type { ApiTimeSeriesIdentifier } from "opendcs-api";
import { lazy, memo, Suspense, useState } from "react";
import { useTranslation } from "react-i18next";
import {
  dateToInputValue,
  formatAbsolute,
  inputValueToDate,
} from "../../../components/controls/idTime";
import { useTimeSeriesData } from "../../../queries/timeSeries";
import { groupByUnits, toDisplaySeries } from "./timeSeriesUtils";
import { TimeSeriesTable } from "./TimeSeriesTable";

function PlotError() {
  const [t] = useTranslation("timeseries");
  return <p role="alert">{t("plot_error")}</p>;
}

const TimeSeriesPlot = lazy(() =>
  import("./TimeSeriesPlot").catch(() => ({ default: PlotError })),
);

export interface TimeSeriesViewerProps {
  identifiers: ApiTimeSeriesIdentifier[];
  initialDateRange?: { start: Date; end: Date };
}

export function TimeSeriesViewer({
  identifiers,
  initialDateRange,
}: TimeSeriesViewerProps) {
  const [t] = useTranslation("timeseries");
  const [{ start, end }, setRange] = useState(() => {
    const end = new Date(initialDateRange?.end ?? Date.now());
    const start = new Date(initialDateRange?.start ?? end.getTime() - 7 * 86400000);
    start.setUTCSeconds(0, 0);
    end.setUTCSeconds(0, 0);
    return { start, end };
  });
  const [draft, setDraft] = useState(() => ({
    start: dateToInputValue(start),
    end: dateToInputValue(end),
  }));
  const from = inputValueToDate(draft.start);
  const to = inputValueToDate(draft.end);
  const invalid = !from || !to || from >= to;
  return (
    <>
      <form
        className="d-flex gap-3 align-items-end flex-wrap my-3"
        onSubmit={(event) => {
          event.preventDefault();
          if (!invalid) setRange({ start: from, end: to });
        }}
      >
        {(["start", "end"] as const).map((field) => (
          <label key={field}>
            {t(field)}
            <input
              className="form-control"
              type="datetime-local"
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
      {start < end && <Results identifiers={identifiers} start={start} end={end} />}
    </>
  );
}

const Results = memo(function Results({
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
            <Suspense fallback={<p>{t("translation:loading_short")}</p>}>
              {Array.from(groups, ([unit, items]) => (
                <TimeSeriesPlot
                  key={unit}
                  series={items}
                  start={start.getTime()}
                  end={end.getTime()}
                />
              ))}
            </Suspense>
          </div>
          <div className="col-lg-5">
            <TimeSeriesTable series={series} />
          </div>
        </div>
      )}
    </>
  );
});
