import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import type { ApiTimeSeriesData, ApiTimeSeriesIdentifier } from "opendcs-api";
import { TimeSeriesTable } from "../timeseries/TimeSeriesTable";
import { hasValues, type CompResults } from "./compResults";

export type RunStatus = "idle" | "running" | "success" | "error";

/** One run of the computation: the only one, or one per selected group member. */
export interface ComputationRun {
  tsid: ApiTimeSeriesIdentifier;
  results: CompResults | null;
}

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

  // Inputs first, so each computed value reads against what it came from.
  const series = useMemo(() => {
    const nameOf = (ts: ApiTimeSeriesData) =>
      ts.tsid?.uniqueString ?? t("computations:run.unknown_ts");
    return [
      ...results.inputs.map((data) => ({
        displayName: t("computations:run.input_series", { name: nameOf(data) }),
        data,
      })),
      ...results.data.map((data) => ({
        displayName: t("computations:run.output_series", { name: nameOf(data) }),
        data,
      })),
    ];
  }, [results, t]);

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
      {showTable && <TimeSeriesTable series={series} />}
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
