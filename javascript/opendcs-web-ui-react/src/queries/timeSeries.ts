import { useMemo } from "react";
import { useQueries, useQuery } from "@tanstack/react-query";
import { TimeSeriesMethodsApi, type ApiTimeSeriesIdentifier } from "opendcs-api";
import { useApi } from "../contexts/app/ApiContext";
import { timeSeriesKeys } from "./keys";

const useTimeSeriesApi = () => {
  const api = useApi();
  const tsApi = useMemo(() => new TimeSeriesMethodsApi(api.conf), [api.conf]);
  return { tsApi, org: api.org };
};

/**
 * Catalog of time series identifiers, used by pickers such as the Time Series
 * Group members chooser. The catalog can be large and changes rarely within a
 * session, so it is cached well past the default staleTime.
 */
export const useTimeSeriesRefsQuery = (active = true, enabled = true) => {
  const { tsApi, org } = useTimeSeriesApi();
  return useQuery<ApiTimeSeriesIdentifier[]>({
    queryKey: timeSeriesKeys.refs(org, active),
    queryFn: () => tsApi.getTimeSeriesRefs(org, active),
    staleTime: 10 * 60_000,
    enabled,
  });
};

function validKey(key: number | undefined): key is number {
  return key != null && Number.isSafeInteger(key) && key >= 0;
}

export const useTimeSeriesData = (
  identifiers: ApiTimeSeriesIdentifier[],
  start: string,
  end: string,
) => {
  const { tsApi, org } = useTimeSeriesApi();
  const needsCatalog = identifiers.some((id) => !validKey(id.key) && !!id.uniqueString);
  const catalog = useTimeSeriesRefsQuery(false, needsCatalog);
  const byName = useMemo(
    () => new Map(catalog.data?.map((id) => [id.uniqueString, id])),
    [catalog.data],
  );
  const resolved = new Map<number, ApiTimeSeriesIdentifier>();
  const errors = new Set<string>();
  for (const id of identifiers) {
    const series = validKey(id.key)
      ? id
      : id.uniqueString && byName.get(id.uniqueString);
    if (series && validKey(series.key)) resolved.set(series.key, series);
    else errors.add(id.uniqueString ?? String(id.key ?? "—"));
  }

  const keys = [...resolved.keys()];
  const queries = useQueries({
    queries: keys.map((key) => ({
      queryKey: [...timeSeriesKeys.all(org), "data", key, start, end],
      queryFn: () => tsApi.getTimeSeriesData(org, key, start, end),
    })),
  });
  const data = queries.flatMap(({ data, isError }, i) => {
    const id = resolved.get(keys[i]);
    if (isError) errors.add(id?.uniqueString ?? String(keys[i]));
    if (!data) return [];
    return [{ ...data, tsid: { ...id, ...data.tsid } }];
  });
  return {
    data,
    errors: [...errors],
    isLoading: (needsCatalog && catalog.isLoading) || queries.some((q) => q.isLoading),
  };
};
