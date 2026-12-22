import Plotly from "plotly.js-basic-dist";
import createPlotlyComponent from "react-plotly.js/factory";
import { useTranslation } from "react-i18next";
import type { DisplaySeries } from "./timeSeriesUtils";

const Plot = createPlotlyComponent(Plotly);

function trace({ readings, color, name, units }: DisplaySeries) {
  const points = Array.from(readings).sort(([a], [b]) => a - b);
  return {
    type: "scatter",
    name,
    line: { color },
    connectgaps: false,
    x: points.map(([time]) => time),
    y: points.map(([, sample]) => sample.value ?? null),
    meta: [name, units],
    customdata: points.map(([, sample]) => {
      const flags = sample.flagsDisplay?.trim();
      return flags ? "<br>" + flags : "";
    }),
    hovertemplate:
      "%{meta[0]}<br>%{x|%Y-%m-%d %H:%M:%S} UTC<br>%{y} %{meta[1]}%{customdata}<extra></extra>",
  };
}

export default function TimeSeriesPlot({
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
  const data = series.map(trace);
  if (!data.some(({ y }) => y.some((value) => value !== null)))
    return (
      <p>
        {name} — {t("empty")}
      </p>
    );

  return (
    <section className="mb-3" role="img" aria-label={name}>
      <Plot
        data={data}
        layout={{
          autosize: true,
          hovermode: "closest",
          xaxis: {
            type: "date",
            range: [start, end],
            title: { text: "UTC" },
            automargin: true,
          },
          yaxis: { title: { text: series[0].units }, automargin: true },
          showlegend: true,
          legend: { orientation: "h" },
          margin: { t: 35, r: 25, b: 50, l: 65 },
        }}
        config={{ displaylogo: false }}
        useResizeHandler
        style={{ width: "100%", height: 380 }}
      />
    </section>
  );
}
