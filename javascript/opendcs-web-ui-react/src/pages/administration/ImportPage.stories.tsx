import type { Meta, StoryObj } from "@storybook/react-vite";
import { http, HttpResponse } from "msw";
import { expect } from "storybook/test";
import { ImportPage } from "./ImportPage";

const meta = {
  component: ImportPage,
} satisfies Meta<typeof ImportPage>;

export default meta;
type Story = StoryObj<typeof meta>;

export const PreviewAndImport: Story = {
  parameters: {
    msw: {
      handlers: [
        http.post("/odcsapi/import/preview", async ({ request }) => {
          if ((await request.text()) !== "<Computations/>") return HttpResponse.error();
          return HttpResponse.json({
            success: true,
            uploadId: "abc",
            importType: "computations",
            counts: { Computation: 3 },
          });
        }),
        http.post("/odcsapi/import/abc/confirm", ({ request }) => {
          const params = new URL(request.url).searchParams;
          if (
            params.get("keepOld") !== "true" ||
            params.get("createTimeSeries") !== "true"
          )
            return HttpResponse.error();
          return HttpResponse.json({
            success: true,
            message: "Imported 3 computations.",
          });
        }),
      ],
    },
  },
  play: async ({ mount, parameters, userEvent }) => {
    const canvas = await mount();
    const t = (key: string) => parameters.i18n.t(`administration:${key}`);
    await userEvent.upload(
      await canvas.findByLabelText(t("chooseFile")),
      new File(["<Computations/>"], "computations.xml"),
    );
    await userEvent.click(canvas.getByRole("button", { name: t("preview") }));
    await expect(await canvas.findByText("Computation: 3")).toBeVisible();
    await userEvent.click(canvas.getByLabelText(t("keepOld")));
    await userEvent.click(canvas.getByLabelText(t("createTimeSeries")));
    await userEvent.click(canvas.getByRole("button", { name: t("import") }));
    await expect(await canvas.findByText("Imported 3 computations.")).toBeVisible();
  },
};

export const FailedPreview: Story = {
  parameters: {
    msw: {
      handlers: [
        http.post(
          "/odcsapi/import/preview",
          () => new HttpResponse(null, { status: 400 }),
        ),
      ],
    },
  },
  play: async ({ mount, parameters, userEvent }) => {
    const canvas = await mount();
    const t = (key: string) => parameters.i18n.t(`administration:${key}`);
    await userEvent.upload(
      await canvas.findByLabelText(t("chooseFile")),
      new File(["invalid"], "samples.input"),
    );
    await userEvent.click(canvas.getByRole("button", { name: t("preview") }));
    await expect(await canvas.findByText(t("previewFailed"))).toBeVisible();
    await expect(
      canvas.queryByRole("button", { name: t("import") }),
    ).not.toBeInTheDocument();
  },
};

export const ImportWithProblems: Story = {
  parameters: {
    msw: {
      handlers: [
        http.post("/odcsapi/import/preview", () =>
          HttpResponse.json({ success: true, uploadId: "abc", importType: "decodes" }),
        ),
        http.post("/odcsapi/import/abc/confirm", () =>
          HttpResponse.json({
            success: false,
            message:
              "Import completed with problems:\n\nNWO-TFSD: Unable to write config.\nNWO-DRMT: Unable to write config.",
          }),
        ),
      ],
    },
  },
  play: async ({ mount, parameters, userEvent }) => {
    const canvas = await mount();
    const t = (key: string) => parameters.i18n.t(`administration:${key}`);
    await userEvent.upload(
      await canvas.findByLabelText(t("chooseFile")),
      new File(["<Database/>"], "decodes.xml"),
    );
    await userEvent.click(canvas.getByRole("button", { name: t("preview") }));
    await userEvent.click(await canvas.findByRole("button", { name: t("import") }));
    const result = await canvas.findByText(/NWO-TFSD/);
    await expect(result.innerText).toContain("Unable to write config.\nNWO-DRMT");
  },
};
