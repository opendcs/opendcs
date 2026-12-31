import { Link } from "react-router-dom";
import { TimeSeriesViewer } from "./TimeSeriesViewer";
import { parseAbsolute } from "../../../components/controls/idTime";
import type { Meta, StoryObj } from "@storybook/react-vite";
import { http, HttpResponse } from "msw";
import { expect, waitFor, screen, fireEvent } from "storybook/test";
import { TimeSeriesPage } from "./TimeSeriesPage";

const catalog = [
  { key: 101, uniqueString: "ALMO.Flow.Inst.1Hour.0.Raw", storageUnits: "cfs" },
  { key: 102, uniqueString: "ALMO.Elev.Inst.1Hour.0.Raw", storageUnits: "ft" },
  { key: 103, uniqueString: "BEND.Flow.Ave.1Day.1Day.Rev", storageUnits: "cfs" },
  { key: 105, uniqueString: "CEDAR.Stage.Inst.15Minutes.0.Raw", storageUnits: "ft" },
  { key: 106, uniqueString: "CEDAR.Flow.Inst.15Minutes.0.Rev", storageUnits: "cfs" },
  { key: 107, uniqueString: "ELK.Elev.Inst.1Hour.0.Raw", storageUnits: "ft" },
  { key: 108, uniqueString: "ELK.Stor.Inst.1Hour.0.Calc", storageUnits: "ac-ft" },
  { key: 109, uniqueString: "FK.Temp-Water.Ave.1Hour.1Hour.Rev", storageUnits: "degF" },
  { key: 110, uniqueString: "FORK.Stage.Max.1Day.1Day.Rev", storageUnits: "ft" },
  { key: 111, uniqueString: "PINE.Precip.Total.1Hour.1Hour.Raw", storageUnits: "in" },
  { key: 112, uniqueString: "PINE.Temp-Air.Inst.1Hour.0.Raw", storageUnits: "degF" },
  { key: 113, uniqueString: "WILLOW.Flow.Ave.6Hours.6Hours.Calc", storageUnits: "cfs" },
];

const [almoFlow, almoElev, bendFlow] = catalog;
const readings = [44, 43, 42, 45, 52, 61, 64, 59, 54, 49, 48, 46, 47, 49, 48];
const readingsWithGap = [36, 36, 36, null, 48, 58, 62, 58, 54, 50, 50, 49, 51, 54, 54];

function readingsHandler(dense = false) {
  return http.get("/odcsapi/tsdata", ({ request }) => {
    const params = new URL(request.url).searchParams;
    const key = Number(params.get("key"));
    const start = parseAbsolute(params.get("start"))!.getTime();
    const end = parseAbsolute(params.get("end"))!.getTime();
    const values = key === bendFlow.key ? readingsWithGap : readings;
    const samples = dense ? Array<number>(101).fill(42) : values;
    const offset = dense ? 0 : key;
    const interval = (end - start) / (samples.length - 1);
    const tsid = catalog.find((row) => row.key === key);
    return HttpResponse.json({
      tsid,
      units: tsid?.storageUnits,
      values: samples.map((value, i) => ({
        sampleTime: new Date(start + interval * i).toISOString(),
        value: value === null ? null : value + offset,
        flagsDisplay: i === 1 ? "S(R+)" : undefined,
      })),
    });
  });
}

async function hover(chart: HTMLElement, value: string, index?: number) {
  await waitFor(() => expect(chart.querySelector(".nsewdrag")).toBeTruthy());
  const area = chart.querySelector(".nsewdrag")!;
  const target = index === undefined ? area : chart.querySelectorAll(".point")[index];
  const rect = target.getBoundingClientRect();
  await fireEvent.mouseMove(area, {
    clientX: rect.left + rect.width / 2,
    clientY: rect.top + rect.height / 2,
  });
  await waitFor(() =>
    expect(chart.querySelector(".hovertext")).toHaveTextContent(value),
  );
  return chart.querySelector(".hovertext");
}

const meta = {
  component: TimeSeriesPage,
  parameters: {
    msw: {
      handlers: {
        tsData: readingsHandler(),
        tsRefs: http.get("/odcsapi/tsrefs", () => HttpResponse.json(catalog)),
      },
    },
  },
} satisfies Meta<typeof TimeSeriesPage>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvas, userEvent }) => {
    await canvas.findByText(almoFlow.uniqueString);
    const search = canvas.getByRole("searchbox");
    await userEvent.type(search, "Mo.eL");
    await waitFor(() => expect(canvas.queryByText(almoFlow.uniqueString)).toBeNull());
    await expect(canvas.getByText(almoElev.uniqueString)).toBeVisible();
    await userEvent.type(search, "zzz");
    await waitFor(() => expect(canvas.queryByText(almoElev.uniqueString)).toBeNull());
    await userEvent.clear(search);
    await userEvent.type(search, "1day");
    await canvas.findByText(bendFlow.uniqueString);
    await expect(canvas.queryByText(almoFlow.uniqueString)).toBeNull();
    await userEvent.clear(search);
    await canvas.findByText(almoFlow.uniqueString);
  },
};

export const ViewSeries: Story = {
  play: async ({ canvas, userEvent, parameters }) => {
    const { i18n } = parameters;
    await userEvent.click(
      await canvas.findByRole("button", {
        name: i18n.t("timeseries:view", { name: almoFlow.uniqueString }),
      }),
    );
    const chart = await canvas.findByRole(
      "img",
      { name: almoFlow.uniqueString },
      { timeout: 5000 },
    );
    await waitFor(() => expect(chart.querySelectorAll(".point")).toHaveLength(15));
    const flagged = await hover(chart, "144 cfs", 1);
    await expect(flagged).toHaveTextContent("S(R+)");
    await expect(flagged).toHaveTextContent(almoFlow.uniqueString);
    await expect(flagged).toHaveTextContent("UTC");
    await expect(await hover(chart, "143 cfs", 2)).not.toHaveTextContent("S(R+)");
    await expect(
      canvas.getByText(i18n.t("translation:date_time") + " (UTC)"),
    ).toBeVisible();
  },
};

export const Compare: Story = {
  play: async ({ canvas, userEvent, parameters }) => {
    const { i18n } = parameters;
    const plot = (count: number) =>
      canvas.getByRole("button", {
        name: i18n.t("timeseries:plot_selected", { count }),
      });
    const checkbox = (name: string) =>
      canvas.findByRole("checkbox", {
        name: i18n.t("timeseries:select", { name }),
      });
    await expect(plot(0)).toBeDisabled();
    await userEvent.click(await checkbox(almoFlow.uniqueString));
    const search = canvas.getByRole("searchbox");
    await userEvent.type(search, "bend");
    await userEvent.click(await checkbox(bendFlow.uniqueString));
    await userEvent.clear(search);
    await expect(await checkbox(almoFlow.uniqueString)).toBeChecked();
    await userEvent.click(plot(2));
    await canvas.findByRole("img", { name: /ALMO.*BEND/ });
    await expect(canvas.getByText("—")).toBeVisible();
  },
};

export const CustomWindow: Story = {
  render: () => (
    <TimeSeriesViewer
      identifiers={[almoFlow, almoElev, bendFlow]}
      initialDateRange={{
        start: new Date("2026-06-01T00:00:37Z"),
        end: new Date("2026-06-08T00:00:54Z"),
      }}
    />
  ),
  play: async ({ canvas, userEvent, parameters }) => {
    const { i18n } = parameters;
    await canvas.findByText("2026-06-01 00:00:00");
    await canvas.findByText("2026-06-08 00:00:00");
    await expect(await canvas.findAllByRole("img")).toHaveLength(2);
    const start = canvas.getByLabelText(i18n.t("timeseries:start"));
    const apply = canvas.getByRole("button", { name: i18n.t("timeseries:apply") });
    await fireEvent.change(start, { target: { value: "2026-06-09T00:00" } });
    await expect(apply).toBeDisabled();
    await fireEvent.change(start, { target: { value: "2026-06-02T06:00" } });
    await userEvent.click(apply);
    await canvas.findByText("2026-06-02 06:00:00");
    await expect(canvas.queryByText("2026-06-01 00:00:00")).toBeNull();
  },
};

export const Empty: Story = {
  parameters: {
    msw: {
      handlers: {
        tsData: http.get("/odcsapi/tsdata", () =>
          HttpResponse.json({ tsid: almoFlow, values: [] }),
        ),
      },
    },
  },
  render: () => <TimeSeriesViewer identifiers={[almoFlow]} />,
  play: async ({ canvas, parameters }) => {
    const { i18n } = parameters;
    await canvas.findByText(i18n.t("timeseries:empty"), { exact: false });
  },
};

export const DeletePreview: Story = {
  play: async ({ canvas, userEvent, parameters }) => {
    const { i18n } = parameters;
    const button = await canvas.findByRole("button", {
      name: i18n.t("timeseries:delete", { name: almoFlow.uniqueString }),
    });
    await userEvent.click(button);
    await screen.findByText(
      i18n.t("timeseries:warning", { name: almoFlow.uniqueString }),
    );
    await userEvent.click(
      screen.getByRole("button", { name: i18n.t("translation:cancel") }),
    );
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    await userEvent.click(button);
    await userEvent.click(
      await screen.findByRole("button", { name: i18n.t("translation:delete") }),
    );
    await canvas.findByText(i18n.t("timeseries:placeholder"));
    await expect(canvas.getByText(almoFlow.uniqueString)).toBeVisible();
  },
};

export const SelectionAcrossPages: Story = {
  play: async ({ canvas, userEvent, parameters }) => {
    const { i18n } = parameters;
    const first = () =>
      canvas.findByRole("checkbox", {
        name: i18n.t("timeseries:select", { name: almoFlow.uniqueString }),
      });
    await userEvent.click(await first());
    await userEvent.click(canvas.getByText("2", { selector: "button" }));
    await userEvent.click((await canvas.findAllByRole("checkbox"))[0]);
    await canvas.findByText(i18n.t("timeseries:plot_selected", { count: 2 }));
    await userEvent.click(canvas.getByText("1", { selector: "button" }));
    await expect(await first()).toBeChecked();
    await userEvent.click(canvas.getByText(i18n.t("timeseries:clear")));
    await expect(await first()).not.toBeChecked();
    await expect(
      canvas.getByRole("button", { name: i18n.t("timeseries:clear") }),
    ).toBeDisabled();
    await userEvent.click(canvas.getByText("2", { selector: "button" }));
    await expect(canvas.getAllByRole("checkbox")[0]).not.toBeChecked();
    await userEvent.click(canvas.getByText("1", { selector: "button" }));
    await userEvent.click(await first());
    await userEvent.click(
      canvas.getByText(i18n.t("timeseries:plot_selected", { count: 1 })),
    );
    const back = await canvas.findByRole("link");
    await userEvent.click(back);
    await expect(await first()).toBeChecked();
  },
};

export const Bookmarks: Story = {
  render: () => (
    <>
      <Link to="?tsid=ALMO.Flow.Inst.1Hour.0.Raw&tsid=Unknown%20%26%20Missing">
        Names
      </Link>
      <TimeSeriesPage />
    </>
  ),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByText("Names"));
    await canvas.findByRole("img", { name: almoFlow.uniqueString });
    await expect(canvas.getByRole("alert")).toHaveTextContent("Unknown & Missing");
  },
};

export const CatalogUnavailable: Story = {
  parameters: {
    msw: {
      handlers: {
        tsRefs: http.get(
          "/odcsapi/tsrefs",
          () => new HttpResponse(null, { status: 503 }),
        ),
      },
    },
  },
  render: () => (
    <TimeSeriesViewer
      identifiers={[almoFlow, { uniqueString: bendFlow.uniqueString }]}
    />
  ),
  play: async ({ canvas }) => {
    await canvas.findByRole("img", { name: almoFlow.uniqueString });
    await expect(canvas.getByRole("alert")).toHaveTextContent(bendFlow.uniqueString);
  },
};

export const DenseConstant: Story = {
  parameters: { msw: { handlers: { tsData: readingsHandler(true) } } },
  render: () => <TimeSeriesViewer identifiers={[almoFlow]} />,
  play: async ({ canvas }) => {
    await hover(await canvas.findByRole("img"), "42 cfs");
  },
};
