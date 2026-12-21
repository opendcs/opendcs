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
package decodes.cwms.validation.dao;

import ilex.util.TextUtil;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.math.BigDecimal;

import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;
import org.opendcs.utils.sql.SqlArrayResources;

import decodes.cwms.CwmsTimeSeriesDb;
import decodes.cwms.validation.AbsCheck;
import decodes.cwms.validation.ConstCheck;
import decodes.cwms.validation.DurCheckPeriod;
import decodes.cwms.validation.RocPerHourCheck;
import decodes.cwms.validation.Screening;
import decodes.cwms.validation.ScreeningCriteria;
import decodes.db.NoConversionException;
import decodes.sql.DbKey;
import decodes.tsdb.DbIoException;
import decodes.tsdb.NoSuchObjectException;
import decodes.tsdb.TimeSeriesIdentifier;
import decodes.util.DecodesSettings;
import opendcs.dai.TimeSeriesDAI;
import opendcs.dao.DaoBase;
import opendcs.dao.DatabaseConnectionOwner;
import opendcs.dao.DbObjectCache;
import oracle.jdbc.OracleConnection;

/**
 * Translates between screening objects and Oracle SQL types.
 */
public class ScreeningDAO extends DaoBase implements ScreeningDAI
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    public static final String module = "ScreeningDAO";

    // Screenings are allowed to stay in the cache for an hour
    protected static DbObjectCache<Screening> cache = new DbObjectCache<Screening>(60 * 60 * 1000L, false);

    /** Columns to read from cwms_v_screening_id to tell if a screening exists. */
    public static final String screenIdTable = "CWMS_V_SCREENING_ID";
    public static final String screenIdColumns = "SCREENING_CODE, SCREENING_ID, SCREENING_ID_DESC, "
        + "PARAMETER_ID, PARAMETER_TYPE_ID, DURATION_ID";

    /** Columns in cwms_v_screening_criteria to read screening criteria info */
    public static final String screenCritTable = "CWMS_V_SCREENING_CRITERIA";
    public static final String screenCritColumns = "SCREENING_CODE, "
        + "SEASON_START_DAY, SEASON_START_MONTH, "
        + "ESTIMATE_EXPRESSION, "
        + "RANGE_REJECT_LO, RANGE_REJECT_HI, RANGE_QUESTION_LO, RANGE_QUESTION_HI, "
        + "RATE_CHANGE_REJECT_FALL, RATE_CHANGE_REJECT_RISE, "
        + "RATE_CHANGE_QUEST_FALL, RATE_CHANGE_QUEST_RISE, "
        + "CONST_REJECT_DURATION, CONST_REJECT_MIN, CONST_REJECT_TOLERANCE, CONST_REJECT_N_MISS, "
        + "CONST_QUEST_DURATION, CONST_QUEST_MIN, CONST_QUEST_TOLERANCE, CONST_QUEST_N_MISS";

    public static final String screenControlTable = "CWMS_V_SCREENING_CONTROL";
    public static final String screenControlColumns = "SCREENING_CODE, "
        + "RANGE_ACTIVE_FLAG, RATE_CHANGE_ACTIVE_FLAG, CONST_ACTIVE_FLAG, DUR_MAG_ACTIVE_FLAG";

    public static final String durMagTable = "CWMS_V_SCREENING_DUR_MAG";
    public static final String durMagColumns = "SCREENING_CODE, SEASON_START_DAY, SEASON_START_MONTH, "
        + "DUR_MAG_DURATION_ID, REJECT_LO, REJECT_HI, QUESTION_LO, QUESTION_HI";

    public ScreeningDAO(DatabaseConnectionOwner tsdb)
        throws DbIoException
    {
        super(tsdb, module);
    }

    @Override
    public void writeScreening(Screening screening)
        throws DbIoException
    {
        log.debug("::writeScreening({}) key={}", screening.getScreeningName(), screening.getScreeningCode());

        // if screening does not have a DbKey, try to get key through the unique id.
        if (DbKey.isNull(screening.getScreeningCode()))
            screening.setScreeningCode(getKeyForId(screening.getScreeningName()));

        try(Connection conn = getConnection())
        {
            String officeId = ((CwmsTimeSeriesDb)db).getDbOfficeId();
            String P_SCREENING_ID = screening.getScreeningName();
            String P_DB_OFFICE_ID = officeId;
            String P_SCREENING_ID_DESC = screening.getScreeningDesc();

            // If it still does not have a key, create the screening id and assign a surrogate key.
            if (DbKey.isNull(screening.getScreeningCode()))
            {
                if (screening.getScreeningName() == null || screening.getScreeningName().length() > 16)
                    throw new DbIoException(module + " invalid screeningId '" + screening.getScreeningName()
                        + "' must be a string of 16 chars or less");

                String P_PARAMETER_ID = screening.getParamId();
                String P_PARAMETER_TYPE_ID = screening.getParamTypeId();
                String P_DURATION_ID = screening.getDurationId();
                log.info("Creating screening '{}' param={}, paramType={}, dur={}, officeId={}",
                         screening.getScreeningName(), screening.getParamId(), screening.getParamTypeId(),
                         screening.getDurationId(), officeId);
                executeProcedure(conn, "{call cwms_vt.create_screening_id(?,?,?,?,?,?)}",
                    P_SCREENING_ID, P_SCREENING_ID_DESC, P_PARAMETER_ID,
                    P_PARAMETER_TYPE_ID, P_DURATION_ID, P_DB_OFFICE_ID);

                screening.setScreeningCode(getKeyForId(screening.getScreeningName()));
                log.info("After creation, screening code = {}", screening.getScreeningCode());

                if (DbKey.isNull(screening.getScreeningCode()))
                    throw new DbIoException("Key for screening '" + screening.getScreeningName()
                        + "' does not exist and cannot be created.");
            }
            else // Screening exists. The only thing that can be changed is the description.
            {
                log.info("Screening already exists with key={}, updating description",
                         screening.getScreeningCode());
                updateDescription(conn, P_SCREENING_ID, P_SCREENING_ID_DESC, P_DB_OFFICE_ID);
            }

            ArrayList<ScreeningCriteria> cpCriteriaArray = screening.getCriteriaSeasons();
            if (cpCriteriaArray.size() == 0)
            {
                log.warn("Screening {} has no criteria sets.", screening.getScreeningName());
                return; // No criteria to write
            }

            storeCriteria(conn, screening);
        }
        catch(SQLException ex)
        {
            String msg = "Unable to write Screening '" + screening.getScreeningName() + "'";
            throw new DbIoException(msg,ex);
        }

    }

    @Override
    public void deleteScreening(Screening screening)
        throws DbIoException
    {
        try (Connection conn = getConnection())
        {
            executeProcedure(conn, "{call cwms_vt.delete_screening_id(?,?,?,?,?,?)}",
                screening.getScreeningName(), screening.getParamId(), screening.getParamTypeId(),
                screening.getDurationId(), "T", ((CwmsTimeSeriesDb)db).getDbOfficeId());
        }
        catch (SQLException ex)
        {
            String msg = "error deleting screening '" + screening.getScreeningName() + "'";
            throw new DbIoException(msg,ex);
        }
    }

    @Override
    public Screening getByKey(DbKey screeningCode)
        throws DbIoException, NoSuchObjectException
    {
        if (DbKey.isNull(screeningCode))
            return null;

        Screening tmp = cache.getByKey(screeningCode);
        if (tmp != null)
            return tmp;

        String q = "select distinct " + screenIdColumns + " from " + screenIdTable
            + " where screening_code = ?"
            + " ORDER BY SCREENING_ID";

        try
        {
            final Screening ret = getSingleResult(q,rs-> {
                    return rs2Screening(rs);
                }, screeningCode);

            if (ret == null)
            {
                throw new NoSuchObjectException("No screening with code=" + screeningCode);
            }

            q = "select distinct " + screenControlColumns + " from " + screenControlTable
                + " where screening_code = ?";
            doQuery(q, rs -> rsAddControl(rs, ret),screeningCode);

            q = "select distinct " + screenCritColumns + " from " + screenCritTable
                + " where screening_code = ?"
                + " and unit_system = 'SI'";
            doQuery(q, rs -> rsAddCriteria(rs, ret),screeningCode);

            q = "select distinct " + durMagColumns + " from " + durMagTable
                + " where screening_code = ?"
                + " and unit_system = 'SI'"
                + " and unit_id = ?";
            doQuery(q, rs -> {
                int day = rs.getInt(2);
                int month = rs.getInt(3);
                ScreeningCriteria crit = getCritFor(ret, day, month);
                if (crit == null)
                {
                    Calendar cal = makeCal(day,month);
                    crit = new ScreeningCriteria(cal);
                    ret.add(crit);
                }
                rsAddDurMag(rs, crit);
            }, screeningCode,ret.getCheckUnitsAbbr());

            checkUnits(ret);
            cache.put(ret);
            return ret;
        }
        catch (SQLException ex)
        {
            String msg = "getByKey(): Error parsing results for query '" + q + "'";
            throw new DbIoException(msg,ex);
        }
    }

    /*
     * TODO: This can probably be converted to a join and be cleaner.
     */
    @Override
    public List<Screening> getAllScreenings() throws DbIoException
    {
        String q = "select distinct " + screenIdColumns + " from cwms_v_screening_id "
            + " ORDER BY SCREENING_ID";

        try
        {
            final List<Screening> ret = getResults(q, rs -> rs2Screening(rs));
            for(Screening s: ret)
            {
                cache.put(s);
            }

            q = "select distinct " + screenCritColumns + " from " + screenCritTable
                + " where upper(db_office_id) = ?"
                + " and (unit_system = 'SI' or unit_system is null)";
            doQuery(q, rs -> {
                DbKey screeningCode = DbKey.createDbKey(rs, 1);
                Screening screening = null;
                for(Screening s : ret)
                    if (s.getScreeningCode().equals(screeningCode))
                    {
                        screening = s;
                        break;
                    }
                if (screening == null)
                {
                    log.warn("Screening criteria with code={} but there is no "
                        + "matching screening id", screeningCode);
                    return; // shouldn't happen
                }
                rsAddCriteria(rs, screening);
            }, ((CwmsTimeSeriesDb)db).getDbOfficeId());

            q = "select distinct " + screenControlColumns + " from " + screenControlTable;
            doQuery(q, rs -> {
                DbKey screeningCode = DbKey.createDbKey(rs, 1);
                Screening screening = null;
                for(Screening s : ret)
                    if (s.getScreeningCode().equals(screeningCode))
                    {
                        screening = s;
                        break;
                    }
                if (screening == null)
                {
                    log.warn("Screening criteria with code={} but there is no matching screening id",
                             screeningCode);
                    return; // shouldn't happen
                }
                rsAddControl(rs, screening);
            });

            q = "select distinct " + durMagColumns + " from " + durMagTable
                + " where upper(db_office_id) = ?"
                + " and (unit_system = 'SI' or unit_system is null)";
            doQuery(q, rs -> {
                DbKey screeningCode = DbKey.createDbKey(rs, 1);
                Screening screening = null;
                for(Screening s : ret)
                    if (s.getScreeningCode().equals(screeningCode))
                    {
                        screening = s;
                        break;
                    }
                if (screening == null)
                    return; // shouldn't happen

                int day = rs.getInt(2);
                int month = rs.getInt(3);
                ScreeningCriteria crit = getCritFor(screening, day, month);
                if (crit == null)
                {
                    Calendar cal = makeCal(day,month);
                    crit = new ScreeningCriteria(cal);
                    screening.add(crit);
                }
                rsAddDurMag(rs, crit);
            },((CwmsTimeSeriesDb)db).getDbOfficeId());

            for(Screening scr : ret)
            {
                checkUnits(scr);
            }

            return ret;
        }
        catch (SQLException ex)
        {
            String msg = "getAllScreenings(): Error parsing results for query '" + q + "'";
            throw new DbIoException(msg,ex);
        }
    }

    /**
     * Called after freshly reading a screening in SI units from the database.
     * @param scr
     */
    private void checkUnits(Screening scr)
    {
        if (DecodesSettings.instance().screeningUnitSystem.equalsIgnoreCase("SI"))
            return;

        String engUnits =
            ((CwmsTimeSeriesDb)this.db).getBaseParam().getEnglishUnits4Param(
                scr.getParamId());
        if (engUnits != null && !engUnits.equalsIgnoreCase(scr.getCheckUnitsAbbr()))
            try
            {
                scr.convertUnits(engUnits);
            }
            catch (NoConversionException ex)
            {
                log.warn("units could not be converted. Screening '{}'", scr.getScreeningName());
            }
    }


    @Override
    public void clearCache()
    {
        cache.clear();
    }

    @Override
    public TsidScreeningAssignment getScreeningForTS(TimeSeriesIdentifier tsid)
        throws DbIoException
    {
        String q = "select distinct screening_code, active_flag "
            + "from CWMS_V_SCREENED_TS_IDS "
            + "where DB_OFFICE_ID = ?"
            + " and TS_CODE = ?";

        try
        {
            TsidScreeningAssignment ret = getSingleResult(q, rs -> {
                DbKey screeningCode = DbKey.createDbKey(rs, 1);
                boolean active = TextUtil.str2boolean(rs.getString(2));
                try
                {
                     Screening screening = getByKey(screeningCode);
                     return new TsidScreeningAssignment(tsid, screening, active);
                }
                catch(DbIoException ex)
                {
                    throw new SQLException("Unable to retrieved screening for Code: " + screeningCode,ex);
                }
                catch(NoSuchObjectException ex)
                {
                    throw new SQLException("Screening Code " + screeningCode + " refers to non-existent screening.",ex);
                }
            },((CwmsTimeSeriesDb)db).getDbOfficeId(),tsid.getKey());
            return ret;
        }
        catch (SQLException ex)
        {
            String msg = "getScreeningForTS() Error reading screening assignment: ";
            throw new DbIoException(msg,ex);
        }
    }



    /**
     * Passed a result set with screenIdColumns, parse & return a Screening object with no criteria.
     * @param rs the result set
     * @return the screening
     * @throws SQLException on error extracting resultset info
     */
    private Screening rs2Screening(ResultSet rs)
        throws SQLException
    {

        DbKey screeningCode = DbKey.createDbKey(rs, 1);
        String id = rs.getString(2);
        String desc = rs.getString(3);
        String paramId = rs.getString(4);

        // Note the screening is created with the storage units ID for the base param ID
        Screening ret = new Screening(screeningCode, id, desc,
            ((CwmsTimeSeriesDb)db).getBaseParam().getStoreUnits4Param(paramId));

        ret.setParamId(paramId);
        ret.setParamTypeId(rs.getString(5));
        ret.setDurationId(rs.getString(6));

        // Now since we always query for SI units, set the check units to this param's
        // SI units
        ret.setCheckUnitsAbbr(((CwmsTimeSeriesDb)db).getBaseParam().getStoreUnits4Param(paramId));

        return ret;
    }


    /**
     * Passed a resultSet with ScreenCritColumns, parse a ScreeningCriteria object
     * and add it to the passed Screening object.
     * @param rs the result set
     * @param screening the screening to which to add
     * @throws SQLException on result set access error
     */
    private void rsAddCriteria(ResultSet rs, Screening screening)
        throws SQLException
    {
//        public static final String screenCritColumns = "SCREENING_CODE, "
//    2        + "SEASON_START_DAY, SEASON_START_MONTH, "
//    4        + "ESTIMATE_EXPRESSION, "
//    5        + "RANGE_REJECT_LO, RANGE_REJECT_HI, RANGE_QUESTION_LO, RANGE_QUESTION_HI, "
//    9        + "RATE_CHANGE_REJECT_RISE, RATE_CHANGE_REJECT_FALL, "
//    11        + "RATE_CHANGE_QUEST_RISE, RATE_CHANGE_QUEST_FALL, "
//    13        + "CONST_REJECT_DURATION, CONST_REJECT_MIN, CONST_REJECT_TOLERANCE, CONST_REJECT_N_MISS, "
//    17        + "CONST_QUEST_DURATION, CONST_QUEST_MIN, CONST_QUEST_TOLERANCE, CONST_QUEST_N_MISS, ";

        int seasonStartDay = rs.getInt(2);
        int seasonStartMonth = rs.getInt(3);
        Calendar seasonStart = seasonStartDay == 0 || seasonStartMonth == 0 ? null :
            makeCal(seasonStartDay, seasonStartMonth);

        ScreeningCriteria crit = new ScreeningCriteria(seasonStart);
        crit.setEstimateExpression(rs.getString(4));

        double lo = rs.getDouble(5);
        if (rs.wasNull())
            lo = Double.NEGATIVE_INFINITY;
        double hi = rs.getDouble(6);
        if (rs.wasNull())
            hi = Double.POSITIVE_INFINITY;
        if (lo != Double.NEGATIVE_INFINITY || hi != Double.POSITIVE_INFINITY)
        {
            crit.addAbsCheck(new AbsCheck('R', lo, hi));
        }

        lo = rs.getDouble(7);
        if (rs.wasNull())
            lo = Double.NEGATIVE_INFINITY;
        hi = rs.getDouble(8);
        if (rs.wasNull())
            hi = Double.POSITIVE_INFINITY;
        if (lo != Double.NEGATIVE_INFINITY || hi != Double.POSITIVE_INFINITY)
        {
            crit.addAbsCheck(new AbsCheck('Q', lo, hi));
        }

        double fall = rs.getDouble(9);
        if (!rs.wasNull())
        {
            double rise = rs.getDouble(10);
            if (!rs.wasNull())
            {
                crit.addRocPerHourCheck(new RocPerHourCheck('R', fall, rise));
            }
        }

        fall = rs.getDouble(11);
        if (!rs.wasNull())
        {
            double rise = rs.getDouble(12);
            if (!rs.wasNull())
            {
                crit.addRocPerHourCheck(new RocPerHourCheck('Q', fall, rise));
            }
        }

        String dur = rs.getString(13);
        if (dur != null && !dur.toLowerCase().startsWith("u"))
        {
            // ctor args: check, duration, min2Check, tolerance, allowedMissing
            crit.addConstCheck(new ConstCheck('R', dur, rs.getDouble(14), rs.getDouble(15), rs.getInt(16)));
        }

        dur = rs.getString(17);
        if (dur != null && !dur.toLowerCase().startsWith("u"))
        {
            // ctor args: check, duration, min2Check, tolerance, allowedMissing
            crit.addConstCheck(new ConstCheck('Q', dur, rs.getDouble(18), rs.getDouble(19), rs.getInt(20)));
        }

// In CCP view, these are moved to separate view.
//        // These flags really should be in the ID view but they are not.
//        // They come from at_screening_criteria and are only available in the criteria view.
//        screening.setRangeActive(TextUtil.str2boolean(rs.getString(21)));
//        screening.setRocActive(TextUtil.str2boolean(rs.getString(22)));
//        screening.setConstActive(TextUtil.str2boolean(rs.getString(23)));
//        screening.setDurMagActive(TextUtil.str2boolean(rs.getString(24)));

        screening.add(crit);
    }


    private void rsAddControl(ResultSet rs, Screening screening)
        throws SQLException
    {
//        public static final String screenControlColumns = "SCREENING_CODE, "
//            + "RANGE_ACTIVE_FLAG, RATE_CHANGE_ACTIVE_FLAG, CONST_ACTIVE_FLAG, DUR_MAG_ACTIVE_FLAG";
        screening.setRangeActive(TextUtil.str2boolean(rs.getString(2)));
        screening.setRocActive(TextUtil.str2boolean(rs.getString(3)));
        screening.setConstActive(TextUtil.str2boolean(rs.getString(4)));
        screening.setDurMagActive(TextUtil.str2boolean(rs.getString(5)));
    }



    /**
     * Passed a result set for durMagColumns and a criteria object, parse the coefficients and
     * add the appropriate DurCheckPeriod objects
     * @param rs the result set
     * @param crit the ScreeningCriteria
     * @throws SQLException on parsing result set
     */
    private void rsAddDurMag(ResultSet rs, ScreeningCriteria crit)
        throws SQLException
    {
//        public static final String durMagColumns = "SCREENING_CODE, SEASON_START_DAY, SEASON_START_MONTH, "
//            + "DUR_MAG_DURATION_ID, REJECT_LO, REJECT_HI, QUESTION_LO, QUESTION_HI";

        String dur = rs.getString(4);
        double lo = rs.getDouble(5);
        if (rs.wasNull())
            lo = Double.NEGATIVE_INFINITY;
        double hi = rs.getDouble(6);
        if (rs.wasNull())
            hi = Double.POSITIVE_INFINITY;
        if (lo != Double.NEGATIVE_INFINITY || hi != Double.POSITIVE_INFINITY)
            crit.addDurCheckPeriod(new DurCheckPeriod('R', dur, lo, hi));

        lo = rs.getDouble(7);
        if (rs.wasNull())
            lo = Double.NEGATIVE_INFINITY;
        hi = rs.getDouble(8);
        if (rs.wasNull())
            hi = Double.POSITIVE_INFINITY;
        if (lo != Double.NEGATIVE_INFINITY || hi != Double.POSITIVE_INFINITY)
            crit.addDurCheckPeriod(new DurCheckPeriod('Q', dur, lo, hi));
    }

    /**
     * Pass screening and day & month as they exist in the table.
     * @param screening the screening
     * @param day the day in the table (0 means null)
     * @param month the month in the table (0 means null)
     * @return the matching criteria object, or null if not found
     */
    private ScreeningCriteria getCritFor(Screening screening, int day, int month)
    {
        for (ScreeningCriteria crit : screening.getCriteriaSeasons())
            if (crit.getSeasonStart() == null)
            {
                if (day == 0 || month == 0)
                    return crit;
            }
            else if (crit.getSeasonStart().get(Calendar.MONTH)+1 == month
                  && crit.getSeasonStart().get(Calendar.DAY_OF_MONTH) == day)
                return crit;
        return null;
    }

    /**
     * Given a string screening ID, return the surrogate key, or null if none exists
     * @param screeningId the unique string screening ID
     * @return surrogate key or DbKey.NullKey if no match in database
     * @throws DbIoException on database SQL error
     */
    @Override
    public DbKey getKeyForId(String screeningId)
        throws DbIoException
    {
        try
        {
            long officeCode = ((CwmsTimeSeriesDb)db).getDbOfficeCode().getValue();
            BigDecimal screeningCode = getSingleResult(
                "select cwms_vt.get_screening_code(?,?) from dual",
                rs -> rs.getBigDecimal(1), screeningId, officeCode);
            return screeningCode == null ? DbKey.NullKey : DbKey.createDbKey(screeningCode.longValue());
        }
        catch (SQLException ex)
        {
            if (ex.toString().contains("DOES_NOT_EXIST"))
                return DbKey.NullKey;

            String msg = "getKeyForId(" + screeningId + ") error.";
            throw new DbIoException(msg,ex);
        }
    }

    /**
     * Passed day & month as they are in the table, return a calendar set to
     * midnight on the specified day/month. Return null if day or month are out of range.
     * Day and month should be 0 (meaning they are null in the table) for criteria that
     * should apply all year.
     * @param day the day, or 0 if all-year
     * @param month the month, or 0 if all-year
     * @return the calender or null
     */
    private Calendar makeCal(int day, int month)
    {
        Calendar cal = null;
        if (day >=1 && day <= 31
         && month >= 1 && month <= 12)
        {
            cal = Calendar.getInstance();
            cal.set(Calendar.MONTH, month-1);
            cal.set(Calendar.DAY_OF_MONTH, day);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            log.debug("ScreeningDAO.makeCal day={}, mon={}, calendar day={}, cal.mon={}",
                    day, month, cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.MONTH));
        }
        else
        {
            log.error("Invalid call to makeCal day={}, month={}", day, month);
        }

        return cal;
    }

    @Override
    public List<TsidScreeningAssignment> getTsidScreeningAssignments(boolean activeOnly)
        throws DbIoException
    {
        String q = "select distinct screening_code, ts_code, active_flag "
            + "from CWMS_V_SCREENED_TS_IDS "
            + "where DB_OFFICE_ID = ?";
        if (activeOnly)
            q = q + " and (upper(ACTIVE_FLAG) = 'T' or upper(ACTIVE_FLAG) = 'Y')";

        final ArrayList<TsidScreeningAssignment> ret = new ArrayList<TsidScreeningAssignment>();

        class TSA
        {
            DbKey screeningCode; DbKey tsCode; boolean active;
            TSA(DbKey sc, DbKey tc, boolean ac) { screeningCode = sc; tsCode = tc; active=ac; }
        };

        ArrayList<TSA> results = new ArrayList<TSA>();

        try (TimeSeriesDAI timeSeriesDAO = db.makeTimeSeriesDAO();)
        {
            doQuery(q,rs -> {
                DbKey screeningCode = DbKey.createDbKey(rs, 1);
                DbKey tsCode = DbKey.createDbKey(rs, 2);
                boolean active = TextUtil.str2boolean(rs.getString(3));
                results.add(new TSA(screeningCode, tsCode, active));
            }, ((CwmsTimeSeriesDb)db).getDbOfficeId());
            // Collect results first, then lookup objects to avoid nested queries.
            for(TSA p : results)
            {
                Screening screening = null;
                try { screening = getByKey(p.screeningCode); }
                catch(NoSuchObjectException ex)
                {
                    log.atWarn().setCause(ex).log("Screening Code {} refers to non-existent screening.", p.screeningCode);
                    continue;
                }
                TimeSeriesIdentifier tsid = null;
                try
                {
                    tsid = timeSeriesDAO.getTimeSeriesIdentifier(p.tsCode);
                }
                catch (NoSuchObjectException ex)
                {
                    log.atWarn()
                       .setCause(ex)
                       .log("Time Series Code {} for screening Screening Code "
                           +"{} refers to non-existent time series.",
                           p.tsCode, p.screeningCode);
                    continue;
                }
                ret.add(new TsidScreeningAssignment(tsid, screening, p.active));
            }
        }
        catch(SQLException ex)
        {
            log.atWarn()
               .setCause(ex)
               .log(".getTsidScreeningAssociations() error in query '{}'", q);
        }
        return ret;
    }

    @Override
    public void assignScreening(Screening screening, TimeSeriesIdentifier tsid, boolean active)
        throws DbIoException
    {
        // Note: CCP ignores the resultant TS ID in the table. Results are assigned via CCP output params.
        // However, the database now fails if a value isn't set due to changes with the format_lrts_input
        //
        try (Connection conn = getConnection();
             SqlArrayResources arrays = new SqlArrayResources();
             CallableStatement assignTs = conn.prepareCall("{call cwms_vt.assign_screening_id(?,?,?)}"))
        {
            assignTs.setString(1, screening.getScreeningName());
            assignTs.setArray(2, arrays.add(createAssignmentArray(conn, tsid, active)));
            assignTs.setString(3, ((CwmsTimeSeriesDb)db).getDbOfficeId());
            assignTs.execute();
        }
        catch (SQLException ex)
        {
            String msg = "assignScreening() error assigning screening '"
                + screening.getScreeningName() + "' to tsid '" + tsid.getUniqueString() + " with activeFlag="
                + active;
            throw new DbIoException(msg,ex);
        }
    }

    /**
     * Given the actual fix was to just assign the input id as the output id so that CWMS DB is happy,
     * this arguably isn't necessary. However, it is a good simple example of how to deal with with SQL UDTs
     * and UDT arrays at that. So I will leave it in place for future reference.
     * @param conn
     * @param tsId
     * @param active
     * @return
     * @throws SQLException
     */
    private Array createAssignmentArray(Connection conn, TimeSeriesIdentifier tsId, boolean active) throws SQLException
    {
        OracleConnection oraConn = conn.unwrap(OracleConnection.class);
        List<Struct> jvmArray = new ArrayList<>();

        Object[] assignment = new Object[]{tsId.getUniqueString(), active ? 'T' : 'F', tsId.getUniqueString()};
        jvmArray.add(oraConn.createStruct("CWMS_T_SCREEN_ASSIGN", assignment));

        return oraConn.createOracleArray("CWMS_T_SCREEN_ASSIGN_ARRAY", jvmArray.toArray());
    }

    @Override
    public void unassignScreening(Screening screening, TimeSeriesIdentifier tsid) throws DbIoException
    {
        try (Connection conn = getConnection())
        {
            executeProcedure(conn,
                "{call cwms_vt.unassign_screening_id(?,"
                    + "cwms_t_cwms_ts_id_array(cwms_t_cwms_ts_id(?)),?,?)}",
                screening.getScreeningName(), tsid != null ? tsid.getUniqueString() : null,
                tsid == null ? "T" : "F", ((CwmsTimeSeriesDb)db).getDbOfficeId());
        }
        catch (SQLException ex)
        {
            throw new DbIoException("Unable to unassign screening", ex);
        }
    }

    @Override
    public void renameScreening(String oldId, String newId) throws DbIoException
    {
        try (Connection conn = getConnection())
        {
            log.info("Renaming screening '{}' to '{}'", oldId, newId);
            executeProcedure(conn, "{call cwms_vt.rename_screening_id(?,?,?)}",
                oldId, newId, ((CwmsTimeSeriesDb)db).getDbOfficeId());
        }
        catch (SQLException ex)
        {
            throw new DbIoException("Error with renameScreening(" + oldId + ", " + newId+")", ex);
        }
    }

    @Override
    public void updateScreeningDescription(String screeningId, String desc) throws DbIoException
    {

        try (Connection conn = getConnection())
        {
            updateDescription(conn, screeningId, desc, ((CwmsTimeSeriesDb)db).getDbOfficeId());
        }
        catch (SQLException ex)
        {
             throw new DbIoException("Error with updateScreeningIdDesc(" + screeningId + ", " + desc+")", ex);
        }
    }

    private void storeCriteria(Connection conn, Screening screening) throws SQLException
    {
        OracleConnection oracleConnection = conn.unwrap(OracleConnection.class);
        try (SqlArrayResources arrays = new SqlArrayResources();
             CallableStatement statement = conn.prepareCall("{call cwms_vt.store_screening_criteria(?,?,?,?,?,?,?,?)}"))
        {
            Array criteria = createCriteriaArray(oracleConnection, screening, arrays);
            Struct control = oracleConnection.createStruct("CWMS_T_SCREENING_CONTROL", new Object[]{
                screening.isRangeActive() ? "T" : "F",
                screening.isRocActive() ? "T" : "F",
                screening.isConstActive() ? "T" : "F",
                screening.isDurMagActive() ? "T" : "F"
            });
            statement.setString(1, screening.getScreeningName());
            statement.setString(2, screening.getCheckUnitsAbbr());
            statement.setArray(3, criteria);
            statement.setString(4, "1Hour");
            statement.setObject(5, control);
            statement.setString(6, "DELETE INSERT");
            statement.setString(7, "T");
            statement.setString(8, ((CwmsTimeSeriesDb)db).getDbOfficeId());
            log.info("Calling storeScreeningCriteria with {} seasons.", screening.getCriteriaSeasons().size());
            statement.execute();
        }
    }

    private Array createDurationCriteriaArray(OracleConnection conn, ScreeningCriteria criteria) throws SQLException
    {
        HashMap<String, Object[]> thresholdsByDuration = new HashMap<>();
        for (DurCheckPeriod period : criteria.getDurCheckPeriods())
        {
            Object[] thresholds = thresholdsByDuration.computeIfAbsent(period.getDuration(),
                duration -> new Object[]{duration, null, null, null, null});
            if (period.getFlag() == 'Q')
            {
                thresholds[3] = BigDecimal.valueOf(period.getLow());
                thresholds[4] = BigDecimal.valueOf(period.getHigh());
            }
            else if (period.getFlag() == 'R')
            {
                thresholds[1] = BigDecimal.valueOf(period.getLow());
                thresholds[2] = BigDecimal.valueOf(period.getHigh());
            }
        }
        List<Struct> durationCriteria = new ArrayList<>();
        for (Object[] thresholds : thresholdsByDuration.values())
        {
            durationCriteria.add(conn.createStruct("CWMS_T_SCREEN_DUR_MAG", thresholds));
        }
        return conn.createOracleArray("CWMS_T_SCREEN_DUR_MAG_ARRAY", durationCriteria.toArray());
    }

    private Array createCriteriaArray(OracleConnection conn, Screening screening, SqlArrayResources arrays)
        throws SQLException
    {
        List<ScreeningCriteria> cpCriteriaArray = screening.getCriteriaSeasons();
        Struct[] criteria = new Struct[cpCriteriaArray.size()];
        for(int critIdx = 0; critIdx < cpCriteriaArray.size(); critIdx++)
        {
            ScreeningCriteria cpCrit = cpCriteriaArray.get(critIdx);

            Array durationCriteria = createDurationCriteriaArray(conn, cpCrit);
            arrays.add(durationCriteria);

            AbsCheck qAbsCheck = cpCrit.getAbsCheckFor('Q');
            AbsCheck rAbsCheck = cpCrit.getAbsCheckFor('R');
            RocPerHourCheck qRocCheck = cpCrit.getRocCheckFor('Q');
            RocPerHourCheck rRocCheck = cpCrit.getRocCheckFor('R');
            ConstCheck qConstCheck = cpCrit.getConstCheckFor('Q');
            ConstCheck rConstCheck = cpCrit.getConstCheckFor('R');

            int startDay = cpCrit.getSeasonStart() == null ? 0 : cpCrit.getSeasonStart().get(Calendar.DAY_OF_MONTH);
            int startMonth = cpCrit.getSeasonStart() == null ? 0 : (cpCrit.getSeasonStart().get(Calendar.MONTH)+1);
            log.info("Preparing crit with season {}/{}", startMonth, startDay);

            criteria[critIdx] = conn.createStruct("CWMS_T_SCREEN_CRIT", new Object[]{
                BigDecimal.valueOf(startDay),
                BigDecimal.valueOf(startMonth),
                rAbsCheck == null ? null : rAbsCheck.getLow() == Double.NEGATIVE_INFINITY ? null : BigDecimal.valueOf(rAbsCheck.getLow()),
                rAbsCheck == null ? null : rAbsCheck.getHigh() == Double.POSITIVE_INFINITY ? null : BigDecimal.valueOf(rAbsCheck.getHigh()),
                qAbsCheck == null ? null : qAbsCheck.getLow() == Double.NEGATIVE_INFINITY ? null : BigDecimal.valueOf(qAbsCheck.getLow()),
                qAbsCheck == null ? null : qAbsCheck.getHigh() == Double.POSITIVE_INFINITY ? null : BigDecimal.valueOf(qAbsCheck.getHigh()),
                rRocCheck == null ? null : rRocCheck.getRise() == Double.POSITIVE_INFINITY ? null : BigDecimal.valueOf(rRocCheck.getRise()),
                rRocCheck == null ? null : rRocCheck.getFall() == Double.NEGATIVE_INFINITY ? null : BigDecimal.valueOf(rRocCheck.getFall()),
                qRocCheck == null ? null : qRocCheck.getRise() == Double.POSITIVE_INFINITY ? null : BigDecimal.valueOf(qRocCheck.getRise()),
                qRocCheck == null ? null : qRocCheck.getFall() == Double.NEGATIVE_INFINITY ? null : BigDecimal.valueOf(qRocCheck.getFall()),

                rConstCheck == null ? null : rConstCheck.getDuration(),
                rConstCheck == null ? null : BigDecimal.valueOf(rConstCheck.getMinToCheck()),
                rConstCheck == null ? null : BigDecimal.valueOf(rConstCheck.getTolerance()),
                rConstCheck == null ? null : BigDecimal.valueOf(rConstCheck.getAllowedMissing()),

                qConstCheck == null ? null : qConstCheck.getDuration(),
                qConstCheck == null ? null : BigDecimal.valueOf(qConstCheck.getMinToCheck()),
                qConstCheck == null ? null : BigDecimal.valueOf(qConstCheck.getTolerance()),
                qConstCheck == null ? null : BigDecimal.valueOf(qConstCheck.getAllowedMissing()),

                cpCrit.getEstimateExpression(),
                durationCriteria
            });
        }

        return arrays.add(conn.createOracleArray("CWMS_T_SCREEN_CRIT_ARRAY", criteria));
    }

    private void updateDescription(Connection conn, String screeningId, String description, String officeId)
        throws SQLException
    {
        executeProcedure(conn, "{call cwms_vt.update_screening_id_desc(?,?,?)}",
            screeningId, description, officeId);
    }

    private void executeProcedure(Connection conn, String sql, String... parameters)
        throws SQLException
    {
        try (CallableStatement statement = conn.prepareCall(sql))
        {
            for (int i = 0; i < parameters.length; i++)
            {
                statement.setString(i + 1, parameters[i]);
            }
            statement.execute();
        }
    }
}