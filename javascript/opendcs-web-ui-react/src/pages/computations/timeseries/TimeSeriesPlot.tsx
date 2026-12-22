import { useTranslation } from "react-i18next";
import { timestamp, type DisplaySeries } from "./timeSeriesUtils";

export function TimeSeriesPlot({
  series,
  start,
  end,
}: {
  series: DisplaySeries[];
  start: number;
  end: number;
}) {
  const [t] = useTranslation("timeseries");
  const name = series.map((s) => s.name).join(", ");
  let low = Infinity,
    high = -Infinity;
  for (const item of series) {
    for (const { value } of item.readings.values()) {
      if (value === undefined) continue;
      low = Math.min(low, value);
      high = Math.max(high, value);
    }
  }
  if (low === Infinity)
    return (
      <p>
        {name} — {t("empty")}
      </p>
    );
  if (low === high) {
    low -= 1;
    high += 1;
  }
  const x = (time: number) =>
    start === end ? 344 : 72 + (544 * (time - start)) / (end - start);
  const y = (value: number) => 300 - (276 * (value - low)) / (high - low);

  return (
    <section className="mb-3">
      <div className="d-flex flex-wrap gap-3">
        <strong>{series[0].units}</strong>
        {series.map((s) => (
          <span className="text-break" key={s.id}>
            <span style={{ color: s.color }}>● </span>
            {s.name}
          </span>
        ))}
      </div>
      <svg
        className="w-100"
        viewBox="0 0 640 350"
        role="img"
        aria-label={name}
        fill="currentColor"
        fontSize="13"
      >
        {[0, 1, 2, 3, 4].map((i) => {
          const tick = low + ((high - low) * i) / 4;
          return (
            <g key={i}>
              <line
                x1="72"
                x2="616"
                y1={y(tick)}
                y2={y(tick)}
                stroke="currentColor"
                opacity=".18"
              />
              <text x="64" y={y(tick) + 4} textAnchor="end">
                {Number(tick.toPrecision(5))}
              </text>
            </g>
          );
        })}

        {series.map(({ readings: values, color, id }) => {
          const readings = Array.from(values, ([time, { value }]) => ({
            time,
            value,
          })).sort((a, b) => a.time - b.time);
          let move = true;
          const path = readings
            .map(({ time, value }) => {
              if (value === undefined) {
                move = true;
                return "";
              }
              const command = move ? "M" : "L";
              move = false;
              return command + x(time) + " " + y(value);
            })
            .join(" ");

          return (
            <g key={id}>
              <path d={path} stroke={color} strokeWidth="2.5" fill="none" />
              {readings.map(
                ({ time, value }, i) =>
                  value !== undefined &&
                  (readings.length < 80 ||
                    (readings[i - 1]?.value === undefined &&
                      readings[i + 1]?.value === undefined)) && (
                    <circle key={i} cx={x(time)} cy={y(value)} r="3" fill={color}>
                      <title>
                        {timestamp(time)} UTC · {value}
                      </title>
                    </circle>
                  ),
              )}
            </g>
          );
        })}
        <text x="72" y="330">
          {timestamp(start)} UTC
        </text>
        {end !== start && (
          <text x="616" y="330" textAnchor="end">
            {timestamp(end)} UTC
          </text>
        )}
      </svg>
    </section>
  );
}
