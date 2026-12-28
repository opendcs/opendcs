package org.opendcs.odcsapi.res;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import decodes.cwms.CwmsTsId;
import decodes.sql.DbKey;
import decodes.tsdb.CTimeSeries;
import decodes.tsdb.DbAlgorithmExecutive;
import decodes.tsdb.DbComputation;
import decodes.tsdb.ParmRef;
import ilex.var.TimedVariable;
import org.junit.jupiter.api.Test;
import org.opendcs.odcsapi.beans.ApiCompResults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

final class ComputationRunTest
{
	private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");
	private static final Instant END = Instant.parse("2026-06-02T00:00:00Z");

	@Test
	void testInputsAreTheBoundRolesInDeclaredOrder()
	{
		CTimeSeries stage = series("SITE.Stage.Inst.1Hour.0.raw");
		CTimeSeries flow = series("SITE.Flow.Inst.1Hour.0.raw");
		DbAlgorithmExecutive executive = mock(DbAlgorithmExecutive.class);
		when(executive.getInputNames()).thenReturn(new String[]{"input2", "input1", "unused", "notMapped"});
		when(executive.getParmRef("input1")).thenReturn(new ParmRef("input1", null, stage));
		when(executive.getParmRef("input2")).thenReturn(new ParmRef("input2", null, flow));
		// An optional role the computation leaves blank: bound to a series with no identifier.
		when(executive.getParmRef("unused")).thenReturn(new ParmRef("unused", null, new CTimeSeries(DbKey.NullKey, "1Hour", "")));
		DbComputation comp = mock(DbComputation.class);
		when(comp.getExecutive()).thenReturn(executive);
		// Never prepared, so it read nothing.
		DbComputation unprepared = mock(DbComputation.class);

		ComputationRun run = ComputationRun.of(List.of(comp, unprepared), List.of());

		assertEquals(List.of(flow, stage), run.inputs());
	}

	@Test
	void testSharedSeriesAreListedOnce()
	{
		CTimeSeries input = series("SITE.Stage.Inst.1Hour.0.raw");
		CTimeSeries first = series("SITE.Flow.Inst.1Hour.0.rev");
		CTimeSeries again = series("SITE.Flow.Inst.1Hour.0.rev");
		CTimeSeries other = series("OTHER.Flow.Inst.1Hour.0.rev");

		ComputationRun run = ComputationRun.of(List.of(reading(input), reading(input)), List.of(first, other, again));

		assertEquals(List.of(input), run.inputs());
		assertEquals(List.of(first, other), run.outputs());
	}

	@Test
	void testSeriesScreenedInPlaceIsOnlyAnOutput()
	{
		CTimeSeries screened = series("SITE.Stage.Inst.1Hour.0.raw");

		ComputationRun run = ComputationRun.of(List.of(reading(screened)), List.of(screened));

		assertTrue(run.inputs().isEmpty());
		assertEquals(List.of(screened), run.outputs());
	}

	@Test
	void testToApiKeepsInputsAndOutputsApart()
	{
		CTimeSeries stage = series("SITE.Stage.Inst.1Hour.0.raw");
		stage.setUnitsAbbr("m");
		stage.addSample(new TimedVariable(Date.from(START), 1.5, 0));
		// Read for context, but outside the window that was asked for.
		stage.addSample(new TimedVariable(Date.from(END.plusSeconds(3600)), 9.0, 0));
		CTimeSeries flow = series("SITE.Flow.Inst.1Hour.0.rev");
		flow.addSample(new TimedVariable(Date.from(START), 20.0, 0));

		ApiCompResults results = ComputationRun.of(List.of(reading(stage)), List.of(flow))
				.toApi(List.of(), START, END, flags -> null);

		assertEquals("SITE.Stage.Inst.1Hour.0.raw", results.getInputs().get(0).getTsid().getUniqueString());
		assertEquals("m", results.getInputs().get(0).getUnits());
		assertEquals(1, results.getInputs().get(0).getValues().size());
		assertEquals(1.5, results.getInputs().get(0).getValues().get(0).getValue());
		assertEquals(20.0, results.getData().get(0).getValues().get(0).getValue());
		assertEquals("SITE.Flow.Inst.1Hour.0.rev", results.getTsIds().get(0).getUniqueString());
	}

	@Test
	void testToApiNamesIntendedOutputsWhenNothingWasComputed()
	{
		CwmsTsId intended = new CwmsTsId();
		intended.setUniqueString("SITE.Flow.Inst.1Hour.0.rev");

		ApiCompResults results = ComputationRun.EMPTY.toApi(List.of(intended), START, END, flags -> null);

		assertEquals("SITE.Flow.Inst.1Hour.0.rev", results.getTsIds().get(0).getUniqueString());
		assertTrue(results.getData().isEmpty());
		assertTrue(results.getInputs().isEmpty());
	}

	/** A computation whose only input is the given series. */
	private static DbComputation reading(CTimeSeries input)
	{
		DbAlgorithmExecutive executive = mock(DbAlgorithmExecutive.class);
		when(executive.getInputNames()).thenReturn(new String[]{"input"});
		when(executive.getParmRef("input")).thenReturn(new ParmRef("input", null, input));
		DbComputation comp = mock(DbComputation.class);
		when(comp.getExecutive()).thenReturn(executive);
		return comp;
	}

	private static CTimeSeries series(String uniqueString)
	{
		CwmsTsId tsid = new CwmsTsId();
		tsid.setUniqueString(uniqueString);
		return new CTimeSeries(tsid);
	}
}
