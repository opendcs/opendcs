import type { ApiTimeSeriesIdentifier } from "opendcs-api";
import { Link, useSearchParams } from "react-router-dom";
import { TimeSeriesViewer } from "./TimeSeriesViewer";
import { useLayoutEffect, useMemo, useState, useRef } from "react";
import { useTranslation } from "react-i18next";
import { AppDataTable } from "../../../components/data-table";
import { useTimeSeriesRefsQuery } from "../../../queries/timeSeries";
import { TSID_COLUMN, tsIdColumns } from "./tsIdColumns";

export const TimeSeriesPage = () => {
  const [params] = useSearchParams();
  const [t] = useTranslation("timeseries");
  const [selectedSeries, setSelectedSeries] = useState<ApiTimeSeriesIdentifier[]>([]);
  const names = params.getAll("tsid").filter(Boolean);
  const identifiers = names.map(
    (uniqueString) =>
      selectedSeries.find((ts) => ts.uniqueString === uniqueString) ?? { uniqueString },
  );
  return identifiers.length ? (
    <div className="content">
      <Link to="/timeseries">← {t("title")}</Link>
      <TimeSeriesViewer identifiers={identifiers} />
    </div>
  ) : (
    <TimeSeriesCatalog selectedSeries={selectedSeries} onChange={setSelectedSeries} />
  );
};

function TimeSeriesCatalog({
  selectedSeries,
  onChange,
}: {
  selectedSeries: ApiTimeSeriesIdentifier[];
  onChange: (series: ApiTimeSeriesIdentifier[]) => void;
}) {
  const [notice, setNotice] = useState(false);
  const container = useRef<HTMLDivElement>(null);
  const selectedSeriesRef = useRef(selectedSeries);
  useLayoutEffect(() => {
    selectedSeriesRef.current = selectedSeries;
    container.current
      ?.querySelectorAll<HTMLInputElement>("input.series-check")
      .forEach((input) => {
        input.checked = selectedSeries.some((ts) => ts.uniqueString === input.value);
      });
  }, [selectedSeries]);
  const [, setParams] = useSearchParams();
  const [t] = useTranslation(["timeseries", "translation"]);
  const { data, isFetching, isError } = useTimeSeriesRefsQuery(false);
  const rows = useMemo(() => data?.filter((ts) => ts.uniqueString) ?? [], [data]);
  const columns = useMemo(
    () => [
      {
        data: null,
        header: "",
        className: "all",
        orderable: false,
        searchable: false,
        render: () => '<input type="checkbox" class="form-check-input series-check" />',
      },
      ...tsIdColumns(t)
        .filter(({ data }) => data !== "key" && data !== "description")
        .map((column) => ({
          ...column,
          searchable: column.data === TSID_COLUMN,
          defaultSort: column.data === TSID_COLUMN ? ("asc" as const) : undefined,
        })),
    ],
    [t],
  );

  function configureSelectionCheckbox(tr: HTMLTableRowElement, data: object) {
    const row = data as ApiTimeSeriesIdentifier;
    const input = tr.querySelector<HTMLInputElement>("input.series-check");
    if (!input || !row.uniqueString) return;
    input.value = row.uniqueString;
    input.setAttribute(
      "aria-label",
      t("timeseries:select", { name: row.uniqueString }),
    );
    input.checked = selectedSeriesRef.current.some(
      (ts) => ts.uniqueString === row.uniqueString,
    );
    input.onchange = () => {
      const others = selectedSeriesRef.current.filter(
        (ts) => ts.uniqueString !== row.uniqueString,
      );
      onChange(input.checked ? [...others, row] : others);
    };
  }

  const plotSeries = (series: ApiTimeSeriesIdentifier[]) =>
    setParams({ tsid: series.map((ts) => ts.uniqueString!) });
  const plotLabel = t("plot_selected", { count: selectedSeries.length });
  const clearLabel = t("clear");

  return (
    <div className="content" ref={container}>
      {isError && <p role="alert">{t("error")}</p>}
      {notice && <p role="status">{t("placeholder")}</p>}
      <AppDataTable
        data={rows}
        loading={isFetching}
        getId={(ts) => ts.uniqueString!}
        columns={columns}
        extraHeaderButtons={[
          {
            text: plotLabel,
            ariaLabel: plotLabel,
            icon: "bi-graph-up",
            variant: "primary",
            disabled: !selectedSeries.length,
            onClick: () => plotSeries(selectedSeries),
          },
          {
            text: clearLabel,
            ariaLabel: clearLabel,
            variant: "outline-secondary",
            disabled: !selectedSeries.length,
            onClick: () => onChange([]),
          },
        ]}
        actionsLabel={t("translation:actions")}
        rowActions={[
          {
            key: "view",
            icon: "bi-graph-up",
            variant: "primary",
            aria: (row) => t("view", { name: row.uniqueString }),
            onClick: ({ row }) => plotSeries([row]),
          },
          {
            key: "delete",
            icon: "bi-trash",
            variant: "danger",
            aria: (row) => t("delete", { name: row.uniqueString }),
            confirm: (row) => t("warning", { name: row.uniqueString }),
            onClick: () => setNotice(true),
          },
        ]}
        dataTableOptions={{
          search: { smart: false },
          rowCallback: configureSelectionCheckbox,
        }}
        caption={t("title")}
        tableId="timeSeriesTable"
      />
    </div>
  );
}
