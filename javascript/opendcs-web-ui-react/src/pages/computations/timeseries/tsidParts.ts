/**
 * Split a time series unique string into its TSID parts for display.
 *
 * CWMS identifiers are six dot-separated parts
 * (location.param.paramType.interval.duration.version); other databases use a
 * different shape, so anything that isn't six parts yields empty columns and
 * the caller falls back to showing the whole identifier.
 */
export interface TsidParts {
  location: string;
  param: string;
  paramType: string;
  interval: string;
  duration: string;
  version: string;
}

const EMPTY_PARTS: TsidParts = {
  location: "",
  param: "",
  paramType: "",
  interval: "",
  duration: "",
  version: "",
};

export const tsidParts = (uniqueString: string | undefined): TsidParts => {
  const parts = (uniqueString ?? "").split(".");
  if (parts.length !== 6) return EMPTY_PARTS;
  const [location, param, paramType, interval, duration, version] = parts;
  return { location, param, paramType, interval, duration, version };
};
