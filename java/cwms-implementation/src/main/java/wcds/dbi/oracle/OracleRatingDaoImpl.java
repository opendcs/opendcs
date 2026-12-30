/*
* Where Applicable, Copyright 2026 OpenDCS Consortium and/or its contributors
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
package wcds.dbi.oracle;

import java.sql.Array;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;

import org.opendcs.database.api.OpenDcsDataRuntimeException;
import org.opendcs.utils.sql.SqlArrayResources;

import oracle.jdbc.OracleConnection;

/**
 * Rough implementation to handle ditching the JOOQ dependencies.
 * Conviently, for this purpose, there's no type checking in ReferenceRating
 *
 * This is slated to be replaced by appropriate updates and implementation classes
 * within the new opendcs-ratings, once there is an actual release.
 *
 * OracleRatingDaoImpl
 */
public class OracleRatingDaoImpl
{
    private static final String CWMS_20_CWMS_T_DATE_TABLE = "CWMS_20.CWMS_T_DATE_TABLE";
    private static final String CWMS_20_CWMS_T_STR_TAB = "CWMS_20.CWMS_T_STR_TAB";
    private static final String CWMS_20_CWMS_T_DOUBLE_TAB_TAB_T = "CWMS_20.CWMS_T_DOUBLE_TAB_TAB_T";
    private static final String CWMS_20_CWMS_T_DOUBLE_TAB = "CWMS_20.CWMS_T_DOUBLE_TAB";
    private final Connection conn;
    private final OracleConnection oraConn;

    public OracleRatingDaoImpl(Connection conn)
    {
        this.conn = conn;
        try
        {
            this.oraConn = conn.unwrap(OracleConnection.class);
        }
        catch (SQLException ex)
        {
            throw new OpenDcsDataRuntimeException("This class is only implemented for CWMS/Oracle database. Check your configuration", ex);
        }
    }

    public double[] rate(String ratingSpecId, String officeId,
                 String[] units,
                 double[][] indVals, long[] valTimes,
                 long ratingTime) throws SQLException
    {
        try (var arrays = new SqlArrayResources();
             var rateStmt = conn.prepareCall("""
                {call
                cwms_rating.rate(
                    p_results     => ?,
                    p_rating_spec => ?,
                    p_values      => ?,
                    p_units       => ?,
                    p_round       => 'F',
                    p_value_times => ?,
                    p_rating_time => ?,
                    p_time_zone   => 'UTC',
                    p_office_id   => ?
                )
                }
             """))
        {
            rateStmt.registerOutParameter(1, Types.ARRAY, CWMS_20_CWMS_T_DOUBLE_TAB);
            rateStmt.setString(2, ratingSpecId);
            rateStmt.setArray(3, arrays.add(createValuesArray(oraConn, indVals)));
            rateStmt.setArray(4, arrays.add(createUnitsArray(oraConn, units)));
            rateStmt.setArray(5, arrays.add(createTimesArray(oraConn, valTimes)));
            rateStmt.setDate(6, new java.sql.Date(ratingTime));
            rateStmt.setString(7, officeId);
            rateStmt.execute();

            var results = rateStmt.getArray(1);

            if (results != null)
            {
                arrays.add(results);
                Double[] retDoubles = (Double[])results.getArray();
                double[] ret = new double[retDoubles.length];
                for (int i = 0; i < ret.length; i++)
                {
                    ret[i] = retDoubles[i];
                }
                return ret;
            }
            else
            {
                return new double[0];
            }
        }
    }

    /**
     * Bind a list of doubles to an appropriate Sql Array instance.
     * Values need to be converted to the non-primitive type before getting assigned to the array.
     *
     * @param conn active OracleConnection
     * @param values
     * @return java.sql.Array instance to use in the setArray call.
     * @throws SQLException
     */
    private static Array createValuesArray(OracleConnection conn, double[] values) throws SQLException
    {
        Double[] bindValues = new Double[values.length];
        for (int i = 0; i < values.length; i++)
        {
            bindValues[i] = values[i];
        }
        return conn.createOracleArray(CWMS_20_CWMS_T_DOUBLE_TAB, bindValues);
    }

    /**
     * Bind a list of lists of doubles to an appropriate Sql Array instance.
     * Values need to be converted to the non-primitive type before getting assigned to the array.
     *
     * @param conn active OracleConnection
     * @param values
     * @return java.sql.Array instance to use in the setArray call.
     * @throws SQLException
     */
    private static Array createValuesArray(OracleConnection conn, double[][] values) throws SQLException
    {
        var structList = new ArrayList<Array>();
        for (int i = 0; i < values.length; i++)
        {
            Double[] row = new Double[values[i].length];
            for (int j = 0; j < values[i].length; j++)
            {
                row[j] = values[i][j];
            }
            var inputs = conn.createOracleArray(CWMS_20_CWMS_T_DOUBLE_TAB, row);
            structList.add(inputs);
        }
        return conn.createOracleArray(CWMS_20_CWMS_T_DOUBLE_TAB_TAB_T, structList.toArray());
    }

    /**
     * Create a java.sql.Array for the Units list.
     * @param conn active OracleConnection instance
     * @param units
     * @return java.sql.Array instance to use in the setArray call
     * @throws SQLException
     */
    private static Array createUnitsArray(OracleConnection conn, String[] units) throws SQLException
    {
        return conn.createOracleArray(CWMS_20_CWMS_T_STR_TAB, units);
    }

    /**
     * Create a java.sql.Array for the value times.
     *
     * The method data type expect a list of java.sql.Date objects.
     *
     * @param conn active OracleConnection instance
     * @param times
     * @return java.sql.Array instance to use in the setArray call
     * @throws SQLException
     */
    private static Array createTimesArray(OracleConnection conn, long[] times) throws SQLException
    {
        java.sql.Date[] dates = new java.sql.Date[times.length];
        for (int i = 0; i < times.length; i++)
        {
            dates[i] = new java.sql.Date(times[i]);
        }
        return conn.createOracleArray(CWMS_20_CWMS_T_DATE_TABLE, dates);
    }

    public double[] reverseRate(String ratingSpecId, String officeId,
                 String[] units,
                 double[] indVals, long[] valTimes,
                 long ratingTime) throws SQLException
    {
        try (var arrays = new SqlArrayResources();
             var rateStmt = conn.prepareCall("""
                {call
                cwms_rating.reverse_rate(
                    p_results     => ?,
                    p_rating_spec => ?,
                    p_values      => ?,
                    p_units       => ?,
                    p_round       => 'F',
                    p_value_times => ?,
                    p_rating_time => ?,
                    p_time_zone   => 'UTC',
                    p_office_id   => ?
                )
                }
             """))
        {
            rateStmt.registerOutParameter(1, Types.ARRAY, CWMS_20_CWMS_T_DOUBLE_TAB);
            rateStmt.setString(2, ratingSpecId);
            rateStmt.setArray(3, arrays.add(createValuesArray(oraConn, indVals)));
            rateStmt.setArray(4, arrays.add(createUnitsArray(oraConn, units)));
            rateStmt.setArray(5, arrays.add(createTimesArray(oraConn, valTimes)));
            rateStmt.setDate(6, new java.sql.Date(ratingTime));
            rateStmt.setString(7, officeId);
            rateStmt.execute();

            var results = rateStmt.getArray(1);

            if (results != null)
            {
                arrays.add(results);
                Double[] retDoubles = (Double[])results.getArray();
                double[] ret = new double[retDoubles.length];
                for (int i = 0; i < ret.length; i++)
                {
                    ret[i] = retDoubles[i];
                }
                return ret;
            }
            else
            {
                return new double[0];
            }
        }
    }
}
