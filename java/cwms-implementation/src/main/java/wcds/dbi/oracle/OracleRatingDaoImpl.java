package wcds.dbi.oracle;

import java.sql.Array;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;

import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.opendcs.utils.sql.SqlArrayResources;
import org.slf4j.Logger;

import oracle.jdbc.OracleConnection;

/**
 * Rough implementation to handle ditching the JOOQ dependencies.
 * Conviently, for this purpose, there's no type checking in ReferenceRating
 * 
 * OracleratingDaoImpl
 */
public class OracleRatingDaoImpl
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    private final Connection conn;

    public OracleRatingDaoImpl(Connection conn)
    {
        this.conn = conn;
    }

    public double[] rate(String ratingSpecId, String officeId,
                 String[] units,
                 double[][] indVals, long[] valTimes,
                 long ratingTime) throws SQLException
    {
        OracleConnection oraConn = conn.unwrap(OracleConnection.class);
        ArrayList<Double> values = new ArrayList<>();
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
            rateStmt.registerOutParameter(1, Types.REF_CURSOR);
            rateStmt.setString(2, ratingSpecId);
            rateStmt.setArray(3, arrays.add(createValuesArray(oraConn, indVals)));
            rateStmt.setArray(4, arrays.add(createUnitsArray(oraConn, units)));
            rateStmt.setArray(5, arrays.add(createTimesArray(oraConn, valTimes)));
            rateStmt.setDate(6, new java.sql.Date(ratingTime));
            rateStmt.setString(7, officeId);
            rateStmt.execute();

            try (var rs = (ResultSet)rateStmt.getObject(1))
            {
                while (rs.next())
                {
                    values.add(rs.getDouble(1));
                    log.info("have {}", rs.getDouble(1));
                }
            }
        }
        return values.stream().mapToDouble(Double::doubleValue).toArray();
    }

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
            var inputs = conn.createOracleArray("CWMS_20.CWMS_T_DOUBLE_TAB", row);
            structList.add(inputs);
        }
        return conn.createOracleArray("CWMS_20.CWMS_T_DOUBLE_TAB_TAB_T", structList.toArray());
    }

    private static Array createUnitsArray(OracleConnection conn, String[] units) throws SQLException
    {
        return conn.createOracleArray("CWMS_20.CWMS_T_STR_TAB", units);
    }

    private static Array createTimesArray(OracleConnection conn, long[] times) throws SQLException
    {
        java.sql.Date[] dates = new java.sql.Date[times.length];
        for (int i = 0; i < times.length; i++)
        {
            dates[i] = new java.sql.Date(times[i]);
        }
        return conn.createOracleArray("CWMS_20.CWMS_T_DATE_TABLE", dates);
    }
}
