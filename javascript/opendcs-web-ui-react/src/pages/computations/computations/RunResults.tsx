import { useMemo } from "react";
import { Table } from "react-bootstrap";
import { useTranslation } from "react-i18next";
import type {
  ApiTimeSeriesData,
  ApiTimeSeriesIdentifier,
  ApiTimeSeriesValue,
} from "opendcs-api";
import { hasValues, type CompResults } from "./compResults";

export type RunStatus = "idle" | "running" | "success" | "error";

/** One run of the computation: the only one, or one per selected group member. */
export interface ComputationRun {
  tsid: ApiTimeSeriesIdentifier;
  results: CompResults | null;
}

/** One table column: a series' values indexed by sample time. */
interface SeriesColumn {
  key: string;
  label: string;
  className?: string;
  byTime: Map<number, ApiTimeSeriesValue>;
}

/**
 * The units the values are in. A computation can convert a series for the run, so the series' own
 * units win over the units it is stored in. The server sends "unknown" when it has none.
 */
const unitsOf = (ts: ApiTimeSeriesData): string | undefined =>
  ts.units && ts.units.toLowerCase() !== "unknown" ? ts.units : ts.tsid?.storageUnits;

const toColumn = (
  ts: ApiTimeSeriesData,
  key: string,
  unknownName: string,
  className?: string,
): SeriesColumn => {
  const byTime = new Map<number, ApiTimeSeriesValue>();
  ts.values?.forEach((v) => {
    if (v.sampleTime) byTime.set(v.sampleTime.getTime(), v);
  });
  const name = ts.tsid?.uniqueString ?? unknownName;
  const units = unitsOf(ts);
  return { key, label: units ? `${name} (${units})` : name, className, byTime };
};

/** Every timestamp in any column, sorted, so each time slice gets one row. */
const pivotTimes = (columns: SeriesColumn[]): number[] =>
  Array.from(new Set(columns.flatMap((c) => [...c.byTime.keys()]))).sort(
    (a, b) => a - b,
  );

/**
 * One value, with its quality flags when the value carries any. The flag encoding is
 * database specific, so the server sends the rendered form -- screening results in particular
 * are what a reviewer is looking for before deciding whether to keep a run's output.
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

/**
 * Inputs and outputs side by side, one row per time slice, so each computed value can be read
 * against the inputs it came from. The time column stays pinned when the table scrolls sideways.
 */
const ResultsTable: React.FC<{ results: CompResults }> = ({ results }) => {
  const { t } = useTranslation(["computations", "translation"]);
  const unknown = t("computations:run.unknown_ts");
  const { inputs, data: outputs } = results;
  const grouped = inputs.length > 0;
  const dividerClass = grouped ? "run-results-first-output" : undefined;

  const columns = useMemo(
    () => [
      ...inputs.map((ts, i) => toColumn(ts, `in${i}`, unknown)),
      ...outputs.map((ts, i) =>
        toColumn(ts, `out${i}`, unknown, i === 0 ? dividerClass : undefined),
      ),
    ],
    [inputs, outputs, unknown, dividerClass],
  );
  const times = useMemo(() => pivotTimes(columns), [columns]);

  const timeHeader = (
    <th rowSpan={grouped ? 2 : 1} className="run-results-time">
      {t("translation:date_time")}
    </th>
  );

  return (
    <div className="run-results">
      <Table
        size="sm"
        bordered
        hover
        className="font-monospace mb-0"
        style={{ fontSize: "0.8rem" }}
      >
        <thead className="table-dark sticky-top">
          {grouped && (
            <tr>
              {timeHeader}
              <th colSpan={inputs.length}>{t("computations:run.inputs")}</th>
              {outputs.length > 0 && (
                <th colSpan={outputs.length} className={dividerClass}>
                  {t("computations:run.outputs")}
                </th>
              )}
            </tr>
          )}
          <tr>
            {!grouped && timeHeader}
            {columns.map((c) => (
              <th key={c.key} className={c.className}>
                {c.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {times.map((ms) => (
            <tr key={ms}>
              <td className="run-results-time text-nowrap">
                {new Date(ms).toLocaleString()}
              </td>
              {columns.map((c) => (
                <td key={c.key} className={c.className}>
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

interface RunResultProps {
  /** Which group member this run was for; absent when the computation is not a group. */
  heading?: string;
  results: CompResults;
  status: RunStatus;
}

const RunResult: React.FC<RunResultProps> = ({ heading, results, status }) => {
  const { t } = useTranslation(["computations"]);
  const hasOutputs = hasValues(results.data);
  const showTable = hasOutputs || hasValues(results.inputs);

  // Said alongside the table, not instead of it: the inputs are still worth seeing when the
  // run computed nothing.
  let note: string | null = null;
  if (results.tsIds.length === 0) {
    note = t("computations:run.no_outputs");
  } else if (!hasOutputs && status === "success") {
    const names = results.tsIds.map(
      (id) => id.uniqueString ?? t("computations:run.unknown_ts"),
    );
    note = `${names.join(", ")} — ${t("computations:run.no_data")}`;
  }
  if (!showTable && note === null) return null;

  return (
    <div className="mt-2">
      {heading !== undefined && (
        <div
          className="fw-semibold mb-1 font-monospace"
          style={{ fontSize: "0.85rem" }}
        >
          {heading}
        </div>
      )}
      {note !== null && (
        <p className="text-muted mb-1" style={{ fontSize: "0.85rem" }}>
          {note}
        </p>
      )}
      {showTable && <ResultsTable results={results} />}
    </div>
  );
};

interface RunResultsProps {
  runs: ComputationRun[];
  isGroup: boolean;
  status: RunStatus;
}

/** The outcome of each run that returned a result. */
export const RunResults: React.FC<RunResultsProps> = ({ runs, isGroup, status }) => {
  const { t } = useTranslation(["computations"]);
  return (
    <>
      {runs.map(({ tsid, results }, i) =>
        results === null ? null : (
          <RunResult
            key={tsid.key ?? i}
            heading={
              isGroup
                ? (tsid.uniqueString ?? t("computations:run.unknown_ts"))
                : undefined
            }
            results={results}
            status={status}
          />
        ),
      )}
    </>
  );
};
