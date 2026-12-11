/*
* Where Applicable, Copyright 2025 OpenDCS Consortium and/or its contributors
*
* Licensed under the Apache License, Version 2.0 (the "License"); you may not
* use this file except in compliance with the License. You may obtain a copy
* of the License at
*
*   http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
* WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
* License for the specific language governing permissions and limitations
* under the License.
*/
package decodes.tsdb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.NavigableMap;
import java.util.Date;
import java.util.Collections;
import java.util.Comparator;
import java.util.Properties;
import java.util.concurrent.ConcurrentSkipListMap;

import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import ilex.var.IFlags;
import ilex.var.TimedVariable;
import ilex.var.NoConversionException;
import decodes.db.Constants;
import decodes.sql.DbKey;

/**
Computational Time Series Class.
This class holds links to meta data and the actual time series data.
*/
public class CTimeSeries
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    /** This is used to display the time series name
     * which is site name "-" ts name */
    private String displayName;

    /** Site datatype ID */
    private DbKey sdi;

    /** The table selector */
    private String tableSelector;

    /** Interval code */
    private String interval;

    /** Model ID (modeled data only) */
    private int modelId;

    /** Model run ID (modeled data only) */
    private int modelRunId;

    /** The units that this data is currently in. */
    private String unitsAbbr;

    /**
     * The ID of the computation that produced this time series, or
     * Constants.undefinedId if this was read from the database.
     */
    private DbKey computationId;

    /** The vector of variables. */
    // TODO: change to NavigableMap<Instant,TimedVariable>
    // The loop for findWithin takes excessive amounts
    // of time with large data especially in loops
    private NavigableMap<Instant,TimedVariable> vars = new ConcurrentSkipListMap<>();

    /** For tracking tasklist records of computations. */
    private ArrayList<Long> taskListRecNums; // Note these ARE integers, not DbKey. <- we're doing Longs now

    /** timeseries  name .used for customised timeseries name in tables and plots **/
    private String briefDescription;


    /**  TimeSeries properties */
    private Properties props = new Properties();

    private static Comparator<TimedVariable> tvComparator =
        new Comparator<TimedVariable>()
        {
            public int compare(TimedVariable v1, TimedVariable v2)
            {
                return v1.getTime().compareTo(v2.getTime());
            }
        };

    /** Database-specific object containing additional meta-data. */
    private TimeSeriesIdentifier timeSeriesIdentifier;

    /** Transient storage for comp processor */
    private HashSet<DbKey> dependentCompIds;

    private boolean _isExpanded = false;

    public void setIsExpanded() { _isExpanded = true; }
    public boolean isExpanded() { return _isExpanded; }

    /**
     * Constructor.
     * @param sdi The site-datatype-id (or ddid for NWIS).
     * @param interval one of the valid interval codes.
     * @param sel The table selector ("R_" or "M_" for HDB, DBNO for NWIS).
     * @see IntervalCodes
     */
    public CTimeSeries( DbKey sdi, String interval, String sel )
    {
        this.sdi = sdi;
        this.interval = interval;
        this.tableSelector = sel;
        this.modelRunId = Constants.undefinedIntKey;
        this.modelId = Constants.undefinedIntKey;
        this.computationId = Constants.undefinedId;
        this.displayName = null;
        unitsAbbr = "unknown";
        dependentCompIds = null;
        taskListRecNums = new ArrayList<>();
    }

    public CTimeSeries(TimeSeriesIdentifier tsId)
    {
        this.sdi = tsId.getKey();
        this.interval = tsId.getInterval();
        this.tableSelector = tsId.getTableSelector();
        this.modelRunId = Constants.undefinedIntKey;
        this.modelId = Constants.undefinedIntKey;
        this.computationId = Constants.undefinedId;
        this.displayName = null;
        unitsAbbr = "unknown";
        this.displayName = tsId.getDisplayName();
        dependentCompIds = null;
        taskListRecNums = new ArrayList<>();
        setTimeSeriesIdentifier(tsId);
    }

    /**
     * Construct time series for a computation parameter.
     */
    public CTimeSeries(DbCompParm parm)
    {
        this(parm.getSiteDataTypeId(), parm.getInterval(),
            parm.getTableSelector());
        this.modelId = parm.getModelId();
        this.displayName = null;
        this.setUnitsAbbr(parm.getUnitsAbbr());
    }

    /**
     * @return the site-datatype-id (SDI for USBR HDB, ddid for USGS NWIS)
     */
    public DbKey getSDI( )
    {
        return sdi;
    }

    /**
     * Sets the site-datatype-id (or ddid for NWIS).
     * @param sdi the id
     */
    public void setSDI( DbKey sdi )
    {
        this.sdi = sdi;
    }

    /**
     * @return the table selector
     */
    public String getTableSelector( )
    {
        return tableSelector;
    }

    /**
     * Sets the table selector.
     * @param sel table selector
     */
    public void setTableSelector( String sel )
    {
        this.tableSelector = sel;
    }

    /**
     * @return string representing the interval of data in this time series.
     * @see IntervalCodes
     */
    public String getInterval( )
    {
        return interval;
    }

    /**
     * Sets the string representing the interval of this time series.
     * @see IntervalCodes
     */
    public void setInterval( String interval )
    {
        this.interval = interval;
    }

    /**
     * @return the model-run-id (HDB modeled data only).
     */
    public int getModelRunId( )
    {
        return modelRunId;
    }

    /**
     * Sets the model-Run-id (HDB modeled data only).
     * @param modelRunId the id
     */
    public void setModelRunId( int modelRunId )
    {
        this.modelRunId = modelRunId;
    }

    /**
     * @return the model-id (HDB modeled data only).
     */
    public int getModelId( )
    {
        return modelId;
    }

    /**
     * Sets the model-id (HDB modeled data only).
     * @param modelId the id
     */
    public void setModelId( int modelId )
    {
        this.modelId = modelId;
    }

    /**
     * @return the computation-id (Constants.undefinedId if this time series
     * is not the result of a computation.
     */
    public DbKey getComputationId( )
    {
        return computationId;
    }

    /**
     * Sets the Computation ID.
     * @param computationId the id
     */
    public void setComputationId( DbKey computationId )
    {
        this.computationId = computationId;
    }

    /**
     * Return sample at the specified index or null if none.
     * @param idx the index
     * @return sample at the specified index or null if none.
     * @deprecated Class is moving to naturally sorted data structure, 
     *  indexed retrieval no longer makes sense.
     */
    @Deprecated (forRemoval = true)
    public synchronized TimedVariable sampleAt( int idx )
    {
        var list = new ArrayList<>(vars.keySet());
        if (idx >= list.size())
        {
            return null;
        }
        var instant = list.get(idx);
        return instant != null ? vars.get(instant) : null;
    }

    /**
     * Return sample at the specified instant, or null.
     * @param instant The desired instant
     * @return
     */
    public TimedVariable sampleAt(Instant instant)
    {
        return vars.get(instant);
    }

    /**
     * Add a sample to the time series.
     * Values are kept in a NavigableMap.
     *
     * If this sample has the exact same time stamp as a value already in the
     * series, then the old value is replaced.
     *
     * @param tv the timed variable to insert.
     */
    public synchronized void addSample(TimedVariable tv)
    {
        var instant = tv.getTime().toInstant();
        vars.put(instant, tv);
    }

    /**
     * Find the sample at the specified time within the fudge factor.
     * @param sec Second value (offset from epoch)
     * @param fudge number of seconds fudge factor.
     * @return TimedVariable or null if not found.
     */
    public TimedVariable findWithin(long sec, int fudge)
    {
        var instant = Instant.ofEpochSecond(sec);
        TimedVariable tv = vars.get(instant);
        if (tv == null)
        {
            // 20170525 Changed second clause below from "dt <= fudge" to "dt < fudge".
            // This will prevent a value from being considered part of two different time
            // slices.
            // Example roundSec=60, so fudge=30. If sec=12:00:00 we want to accept
            // 11:59:30...12:00:29
            // because 12:00:30 would be considered part of the 12:01 timeslice.
            var rangeMap = vars.subMap(instant.minusSeconds(fudge), true, instant.plusSeconds(fudge), false);
            if (rangeMap.size() == 1)
            {
                tv = rangeMap.firstEntry().getValue();
            }
            else if (rangeMap.size() > 1)
            {
                var lower = rangeMap.firstEntry();
                var upper = rangeMap.lastEntry();
                tv = (lower.getKey().toEpochMilli()-instant.toEpochMilli()) < (upper.getKey().toEpochMilli()-instant.toEpochMilli()) ? lower.getValue() : upper.getValue();
            }
        }
        return tv;
    }

    /**
     * Convenience method which can be called with a date object.
     * @param d
     * @param fudge
     * @return
     */
    public TimedVariable findWithin(Date d, int fudge)
    {
        return findWithin(d.getTime()/1000L, fudge);
    }

    /**
     * Delete any variables in this time series with the specified time
     * within the specified fudge factor.
     * @return true if a value was deleted.
     */
    public boolean deleteWithin(long sec, int fudge)
    {
        var instant = Instant.ofEpochSecond(sec);
        boolean ret = vars.remove(instant) != null;
        if (!ret)
        {
            var range = vars.subMap(instant.minusSeconds(fudge), true, instant.plusSeconds(fudge), true);
            ret = !range.isEmpty();
            range.clear();
        }
        return ret;
    }

    public void deleteAll()
    {
        vars.clear();
    }

    /**
     * @return number of samples in the time series.
     */
    public int size( )
    {
        return vars.size();
    }

    /**
     * After the fact sorting, do this if you change any of the time tags
     * in the variables in this list and need to re-order them.
     * 
     * @deprecated class changed to use of navigable map. manual sorting is no longer required.
     */
    @Deprecated(forRemoval = true, since = "2026/12/10")
    public synchronized void sort()
    {
        //Collections.sort(vars, tvComparator);
    }

    /**
     * @return a string that identifies this time series, suitable for display
     * in log messages.
     */
    public String getNameString()
    {
        if (timeSeriesIdentifier != null)
        {
            return timeSeriesIdentifier.getDisplayName();
        }
        String r = tableSelector + interval + ",sdi=" + sdi;
        if (modelId != Constants.undefinedIntKey)
        {
            r = r + ",modelId=" + modelId;
        }
        if (modelRunId != Constants.undefinedIntKey)
        {
            r = r + ",modelRunId=" + modelId;
        }
        return r;
    }

    /**
     * Find the previous sample to the passed time. That is, the latest sample
     * with a time before the value specified.
     * @param sec the time.
     * @return the previous sample to the passed time, or null if none.
     */
    public TimedVariable findPrev(long sec)
    {
        return findPrev(new Date(sec*1000L));
    }

    /**
     * Find the previous sample to the reference. That is, the latest sample
     * with a time before the value specified.
     * @param ref the time.
     * @return the previous sample to the passed time, or null if none.
     */
    public TimedVariable findPrev(Date ref)
    {
        if (vars.isEmpty())
        {
            return null;
        }
        var instant = ref.toInstant();
        var entry = vars.lowerEntry(instant);
        return entry != null ? entry.getValue() : null;
    }

    /**
     * Find the next sample to the passed time. That is, the earliest sample
     * with a time greater than the value specified.
     * @param sec the time.
     * @return the next sample to the passed time, or null if none.
     */
    public TimedVariable findNext(long sec)
    {
        return findNext(new Date(sec*1000L));
    }

    /**
     * Find the next sample to the reference. That is, the earliest sample
     * with a time greater than the value specified.
     * @param ref the time.
     * @return the next sample to the passed time, or null if none.
     */
    public TimedVariable findNext(Date ref)
    {
        if (vars.isEmpty())
        {
            return null;
        }
        var instant = ref.toInstant();
        var entry = vars.higherEntry(instant);
        return entry != null ? entry.getValue() : null;
    }

    /**
     *
     * @param ref
     * @return index of first value after or equal to the reference date, or -1 if none.
     */
    public int findNextIdx(Date ref)
    {
        var instant = ref.toInstant();
        var list = new ArrayList<>(vars.keySet());
        for(int idx = 0; idx < list.size(); idx++)
            if (!list.get(idx).isBefore(instant))
                return idx;
        return -1;
    }

    /**
     * Attempt to interpolate a value at the specified time by looking at
     * the previous and next values.
     * @param sec the time.
     * @return the interpolated value, or null if can't compute.
     */
    public TimedVariable findInterp(long sec)
    {
        // If we have a value at the specified time, just return it.
        TimedVariable tv = this.findWithin(sec, 0);
        if (tv != null)
            return tv;

        TimedVariable prev = findPrev(sec);
        TimedVariable next = findNext(sec);
        if (prev == null || next == null)
            return null;

        long prevSec = (prev.getTime().getTime() / 1000L);
        long nextSec = (next.getTime().getTime() / 1000L);
        long timeRange = nextSec - prevSec;
        log.trace("findInterp(sec={}) prevSec={}, nextSec={}", sec, prevSec, nextSec);
        if (timeRange == 0)
            return null;

        double pos = (double)(sec - prevSec) / (double)timeRange;

        double prevVal = 0.0;
        double nextVal = 0.0;
        try
        {
            prevVal = prev.getDoubleValue();
            nextVal = next.getDoubleValue();
        }
        catch(ilex.var.NoConversionException ex)
        {
            log.atWarn().setCause(ex).log("Attempt to interpolate a non-number.");
            return null;
        }
        double val = prevVal + (nextVal - prevVal) * pos;
        TimedVariable ret = new TimedVariable(val);
        ret.setTime(new Date(sec * 1000L));
        return ret;
    }

    /**
     * Find the closest sample to the passed time.
     * @param sec the time.
     * @return the closest sample to the passed time, or null if empty.
     */
    public TimedVariable findClosest(long sec)
    {
        TimedVariable prev = findPrev(sec);
        TimedVariable next = findNext(sec);
        if (prev == null || next == null)
            return null;

        long prevSec = (prev.getTime().getTime() / 1000L);
        long nextSec = (next.getTime().getTime() / 1000L);
        return new TimedVariable(
            (sec - prevSec) <= (nextSec - sec) ? prev : next,
            new Date(sec * 1000L));
    }

    /**
     * Returns true if this time series contains data marked DB_ADDED or
     * DB_DELETED. This method is used by the resolver to determine if this
     * time series should be considered a trigger for computations.
     *
     * @return true if this time series contains data marked DB_ADDED or
     * DB_DELETED.
     */
    public boolean hasAddedOrDeleted()
    {
        return vars.values()
                   .parallelStream()
                   .anyMatch(tv -> (tv.getFlags() & (VarFlags.DB_ADDED|VarFlags.DB_DELETED)) != 0);
    }

    /**
     * @return the units that this time series is currently in.
     */
    public String getUnitsAbbr() { return unitsAbbr; }

    /** Sets the units that this time series is in. */
    public void setUnitsAbbr(String abbr) { unitsAbbr = abbr; }

    public String getDisplayName()
    {
        return displayName != null ? displayName : ("sdi=" + sdi);
    }

    public void setDisplayName(String displayName)
    {
        this.displayName = displayName;
    }

    /**
     * @return the minimum value in the series, or the
     * specified default if the series is empty.
     */
    public double getMinValue(double defaultMin)
    {
        return getMinValue(defaultMin, null, null);
    }

    /**
     * Get minimum value within specified time range.
     * @param start start of time-range or null to consider earliest data.
     * @param end end of time-range or null to consider latest data.
     * @return  the minimum value in the specified time range, or the default
     * value if no values in the range.
     */
    public double getMinValue(double defaultMin, Date start, Date end)
    {
        var startInstant = start != null ? start.toInstant() : vars.firstKey();
        var endInstant = end != null ? end.toInstant() : vars.lastKey();
        var subRange = vars.subMap(startInstant, endInstant);
        return subRange.values()
                       .parallelStream()
                       .filter(tv -> (tv.getFlags() & IFlags.IS_MISSING) == 0)
                       .map(TimedVariable::tryGetDoubleValue)
                       .filter(tv -> tv != Double.NEGATIVE_INFINITY) // SHOULD be covered by the missing filter above, but just in case.
                       .filter(tv -> tv != Double.MAX_VALUE)
                       .min(Double::compareTo).orElse(defaultMin);
    }

    /**
     * @return  the maximum value in the entire time series, or the default
     * value if the time series is empty.
     */
    public double getMaxValue(double defaultMax)
    {
        return getMaxValue(defaultMax, null, null);
    }

    /**
     * Get maximum value within specified time range.
     * @param start start of time-range or null to consider earliest data.
     * @param end end of time-range or null to consider latest data.
     * @return  the maximum value in the specified time range, or the default
     * value if no values in the range.
     */
    public double getMaxValue(double defaultMax, Date start, Date end)
    {
        var startInstant = start != null ? start.toInstant() : vars.firstKey();
        var endInstant = end != null ? end.toInstant() : vars.lastKey();
        var subRange = vars.subMap(startInstant, endInstant);
        return subRange.values()
                .parallelStream()
                .filter(tv -> (tv.getFlags() & IFlags.IS_MISSING) == 0)
                .map(TimedVariable::tryGetDoubleValue)
                .filter(tv -> tv != Double.NEGATIVE_INFINITY) // SHOULD be covered by the missing filter above, but just
                                                              // in case.
                .filter(tv -> tv != Double.MAX_VALUE)
                .max(Double::compareTo).orElse(defaultMax);
    }


    /**
     * Each database implementation can store additional meta-data in an
     * opaque object inside the time-series.
     */
    public void setTimeSeriesIdentifier(TimeSeriesIdentifier timeSeriesIdentifier)
    {
        this.timeSeriesIdentifier = timeSeriesIdentifier;
        if (unitsAbbr == null || unitsAbbr.trim().length() == 0 || unitsAbbr.trim().equalsIgnoreCase("unknown"))
            unitsAbbr = this.timeSeriesIdentifier.getStorageUnits();
    }

    /**
     * Each database implementation can store additional meta-data in an
     * opaque object inside the time-series.
     */
    public TimeSeriesIdentifier getTimeSeriesIdentifier()
    {
        return timeSeriesIdentifier;
    }

    /**
     * @return list of IDs to computations that use this TS as input,
     *  or null if none.
     **/
    public HashSet<DbKey> getDependentCompIds()
    {
        if (dependentCompIds == null)
            dependentCompIds = new HashSet<DbKey>();
        return dependentCompIds;
    }

    /** Adds a computation ID to this TS's list. */
    public void addDependentCompId(DbKey compId)
    {
        if (dependentCompIds == null)
            dependentCompIds = new HashSet<DbKey>();
        dependentCompIds.add(compId);
    }

    /** @return the list of tasklist record nums used to populate this ts. */
    public ArrayList<Long> getTaskListRecNums() { return taskListRecNums; }

    /** Adds a recnum to the list of tasklist record nums. */
    public void addTaskListRecNum(long recnum) { taskListRecNums.add(recnum); }

    /** Clears the list of tasklist record nums. */
    public void clearTaskListRecNums() { taskListRecNums.clear(); }

    /**
     * @return the tsName
     */
    public String getBriefDescription()
    {
        return briefDescription;
    }

    /**
     * @param briefDescription sets the brief description of the time series.
     * 
     */
    public void setBriefDescription(String briefDescription)
    {
        this.briefDescription = briefDescription;
    }

    /**
     * @return the props
     */
    public Properties getProperties() {
        return props;
    }

    /**
     * Adds a property to this time series.
     * @param name the property name.
     * @param value the property value.
     */
    public void setProperty(String name, String value)
    {
        props.setProperty(name, value);
    }

    public Collection<TimedVariable> getAll()
    {
        return Collections.unmodifiableCollection(this.vars.values());
    }
}