package org.opendcs.odcsapi.res;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;

import decodes.tsdb.CTimeSeries;
import decodes.tsdb.DbAlgorithmExecutive;
import decodes.tsdb.DbComputation;
import decodes.tsdb.ParmRef;
import decodes.tsdb.TimeSeriesIdentifier;
import org.opendcs.odcsapi.beans.ApiCompResults;
import org.opendcs.odcsapi.beans.ApiTimeSeriesData;
import org.opendcs.odcsapi.beans.ApiTimeSeriesIdentifier;
import org.opendcs.odcsapi.util.APIStreamMapper;
import org.opendcs.odcsapi.util.DTOMappers;

/**
 * What a manual run read and what it computed, one entry per time series. Neither is written to
 * the database.
 */
record ComputationRun(List<CTimeSeries> inputs, List<CTimeSeries> outputs)
{
	/** A run that failed before it computed anything. */
	static final ComputationRun EMPTY = new ComputationRun(List.of(), List.of());

	/**
	 * @param comps the computations after they have run
	 * @param computed every output series they handed back, repeats included
	 */
	static ComputationRun of(List<DbComputation> comps, List<CTimeSeries> computed)
	{
		Map<String, CTimeSeries> outputs = distinctByName(computed);
		Map<String, CTimeSeries> inputs = distinctByName(inputsOf(comps));
		// A computation that writes back to its own input (screening in place) holds one series
		// object for both roles, so its "input" values are already the output. Show it once.
		inputs.keySet().removeAll(outputs.keySet());
		return new ComputationRun(List.copyOf(inputs.values()), List.copyOf(outputs.values()));
	}

	/**
	 * @param intended parm-derived description of the outputs the computation was meant to write,
	 *                 used to name them when the run produced nothing
	 * @param flagRenderer renders quality flags for display. Only the database implementation
	 *                     knows how its flag word is encoded, and whoever reviews a run needs to
	 *                     see them -- screening results in particular.
	 */
	ApiCompResults toApi(List<TimeSeriesIdentifier> intended, Instant start, Instant end,
			IntFunction<String> flagRenderer)
	{
		List<TimeSeriesIdentifier> reported = outputs.stream()
				.map(CTimeSeries::getTimeSeriesIdentifier)
				.filter(Objects::nonNull)
				.toList();

		ApiCompResults results = new ApiCompResults();
		results.setStartTime(start.toString());
		results.setEndTime(end.toString());
		results.setTsIds(APIStreamMapper.mapList(
				reported.isEmpty() ? intended : reported, ApiTimeSeriesIdentifier.class));
		results.setInputs(dataOf(inputs, start, end, flagRenderer));
		results.setData(dataOf(outputs, start, end, flagRenderer));
		return results;
	}

	private static List<ApiTimeSeriesData> dataOf(List<CTimeSeries> series, Instant start, Instant end,
			IntFunction<String> flagRenderer)
	{
		return series.stream()
				.map(cts -> DTOMappers.dataMap(cts, Date.from(start), Date.from(end), flagRenderer))
				.toList();
	}

	/**
	 * Read from the executive's parm refs, not the shared DataCollection, because that collection
	 * also holds the output series.
	 */
	private static List<CTimeSeries> inputsOf(List<DbComputation> comps)
	{
		List<CTimeSeries> inputs = new ArrayList<>();
		for(DbComputation comp : comps)
		{
			DbAlgorithmExecutive executive = comp.getExecutive();
			if(executive == null)
			{
				// Never prepared, so it read nothing.
				continue;
			}
			for(String role : executive.getInputNames())
			{
				ParmRef ref = executive.getParmRef(role);
				if(ref != null && ref.timeSeries != null && ref.timeSeries.getTimeSeriesIdentifier() != null)
				{
					inputs.add(ref.timeSeries);
				}
			}
		}
		return inputs;
	}

	/**
	 * A group computation resolves into one concrete computation per trigger, and several of those
	 * can share a series.
	 */
	private static Map<String, CTimeSeries> distinctByName(List<CTimeSeries> series)
	{
		Map<String, CTimeSeries> distinct = new LinkedHashMap<>();
		for(CTimeSeries cts : series)
		{
			TimeSeriesIdentifier tsid = cts.getTimeSeriesIdentifier();
			distinct.putIfAbsent(tsid != null ? tsid.getUniqueString() : cts.getNameString(), cts);
		}
		return distinct;
	}
}
