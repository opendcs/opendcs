import { expect, test } from "vitest";
import { tsidParts } from "./tsidParts";

test("tsidParts breaks a six-part CWMS identifier into its columns", () => {
  expect(tsidParts("OKVI4.Stage.Inst.15Minutes.0.raw")).toEqual({
    location: "OKVI4",
    param: "Stage",
    paramType: "Inst",
    interval: "15Minutes",
    duration: "0",
    version: "raw",
  });
});

test("tsidParts yields empty parts for identifiers that aren't six parts", () => {
  expect(tsidParts("SITE.HG.Hour").location).toEqual("");
  expect(tsidParts(undefined).version).toEqual("");
});
