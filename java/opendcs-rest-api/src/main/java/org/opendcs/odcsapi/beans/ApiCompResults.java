package org.opendcs.odcsapi.beans;

import java.util.ArrayList;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public final class ApiCompResults
{
	@Schema(description = "List of time series IDs for which results are available.", example = "LOC.Elev.Total.1Day.1Day.CWMS,LOC2.Temp.Avg.1Day.1Day.CWMS")
	private List<ApiTimeSeriesIdentifier> tsIds;

	@Schema(description = "Start time for the results. Uses Instant for representation", example = "2025-01-01T00:00:00Z")
	private String startTime;

	@Schema(description = "End time for the results. Uses Instant for representation", example = "2025-01-01T00:00:00Z")
	private String endTime;

	@Schema(description = "The computed values, returned inline. A manual run does not write its "
			+ "output to the database -- the operator reviews these values and decides -- so this "
			+ "is the only place the results of the run exist.")
	private List<ApiTimeSeriesData> data = new ArrayList<>();

	@Schema(description = "The input values the computation read for the same window, so each "
			+ "computed value can be compared with the inputs at that time.")
	private List<ApiTimeSeriesData> inputs = new ArrayList<>();

	public List<ApiTimeSeriesIdentifier> getTsIds()
	{
		return tsIds;
	}

	public String getStartTime()
	{
		return startTime;
	}

	public String getEndTime()
	{
		return endTime;
	}

	public void setEndTime(String endTime)
	{
		this.endTime = endTime;
	}

	public void setStartTime(String startTime)
	{
		this.startTime = startTime;
	}

	public void setTsIds(List<ApiTimeSeriesIdentifier> tsIds)
	{
		this.tsIds = tsIds;
	}

	public List<ApiTimeSeriesData> getData()
	{
		return data;
	}

	public void setData(List<ApiTimeSeriesData> data)
	{
		this.data = data;
	}

	public List<ApiTimeSeriesData> getInputs()
	{
		return inputs;
	}

	public void setInputs(List<ApiTimeSeriesData> inputs)
	{
		this.inputs = inputs;
	}
}
