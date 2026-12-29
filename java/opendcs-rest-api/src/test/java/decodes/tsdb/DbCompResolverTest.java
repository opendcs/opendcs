package decodes.tsdb;

import java.util.List;

import decodes.cwms.CwmsTsId;
import decodes.db.Constants;
import decodes.db.DataType;
import decodes.sql.DbKey;
import opendcs.dai.TimeSeriesDAI;
import opendcs.opentsdb.OpenTsdb;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * How {@link DbCompResolver#makeConcrete} binds the inputs of a group computation. Lives in this
 * module because it needs Mockito: the real parm matching of {@link OpenTsdb} runs, without a
 * database behind it.
 */
final class DbCompResolverTest
{
    private static final TimeSeriesIdentifier STAGE = tsid(1, "SITE.Stage.Inst.1Hour.0.raw");
    private static final TimeSeriesIdentifier PRECIP = tsid(2, "SITE.Precip.Inst.1Hour.0.raw");
    private static final TimeSeriesIdentifier BASE = tsid(3, "SITE.Stage.Inst.1Hour.0.base");

    private final OpenTsdb tsdb = mock(OpenTsdb.class);
    private final TimeSeriesDAI tsDai = mock(TimeSeriesDAI.class);

    @BeforeEach
    void useRealParmMatching() throws Exception
    {
        when(tsdb.transformTsidByCompParm(any(TimeSeriesDAI.class), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenCallRealMethod();
        when(tsdb.transformUniqueString(any(), any())).thenCallRealMethod();
        when(tsDai.getTimeSeriesIdentifier(anyString())).thenAnswer(call ->
        {
            for (TimeSeriesIdentifier tsid : List.of(STAGE, PRECIP, BASE))
            {
                if (tsid.getUniqueString().equalsIgnoreCase(call.getArgument(0)))
                {
                    return tsid;
                }
            }
            throw new NoSuchObjectException("No time series " + call.getArgument(0));
        });
    }

    @Test
    void testUnusedOptionalInputStaysUnassigned() throws Exception
    {
        DbComputation comp = comp(input("input1", "Stage", "raw"), input("input2", "Precip", "raw"), blank("input3"));
        comp.setProperty("input3_MISSING", "ignore");

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, STAGE, comp, true);

        assertEquals(STAGE.getKey(), boundTo(concrete, "input1"));
        assertEquals(PRECIP.getKey(), boundTo(concrete, "input2"));
        assertUnassigned(concrete, "input3");
    }

    /** Parms are read from the database in no set order, and any input can hold the trigger. */
    @Test
    void testUnusedInputIsRecognizedWhateverTheOrderOrTrigger() throws Exception
    {
        DbComputation comp = comp(blank("input3"), input("input1", "Stage", "raw"), input("input2", "Precip", "raw"));
        comp.setProperty("input3_MISSING", "ignore");

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, PRECIP, comp, true);

        assertEquals(STAGE.getKey(), boundTo(concrete, "input1"));
        assertEquals(PRECIP.getKey(), boundTo(concrete, "input2"));
        assertUnassigned(concrete, "input3");
    }

    /** Algorithms such as ScalerAdder declare their inputs optional for every computation. */
    @Test
    void testOptionalCanComeFromTheAlgorithm() throws Exception
    {
        DbComputation comp = comp(input("input1", "Stage", "raw"), blank("input2"));
        DbCompAlgorithm algorithm = new DbCompAlgorithm("ScalerAdder");
        algorithm.setProperty("input2_MISSING", "ignore");
        comp.setAlgorithm(algorithm);

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, STAGE, comp, true);

        assertUnassigned(concrete, "input2");
    }

    /** A blank parm is also how a computation says "the group member as it is". */
    @Test
    void testBlankRequiredInputIsTheTrigger() throws Exception
    {
        DbComputation comp = comp(input("input1", "Stage", "raw"), blank("input2"));

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, STAGE, comp, true);

        assertEquals(STAGE.getKey(), boundTo(concrete, "input2"));
    }

    /** The same, for an algorithm whose inputs are all optional: nothing else holds the trigger. */
    @Test
    void testBlankOptionalInputIsTheTriggerWhenNoOtherInputIs() throws Exception
    {
        DbComputation comp = comp(blank("input1"), input("input2", "Stage", "base"));
        comp.setProperty("input1_MISSING", "ignore");
        comp.setProperty("input2_MISSING", "ignore");

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, STAGE, comp, true);

        assertEquals(STAGE.getKey(), boundTo(concrete, "input1"));
        assertEquals(BASE.getKey(), boundTo(concrete, "input2"));
    }

    @Test
    void testBlankOptionalInputWithTimeOffsetIsTheTrigger() throws Exception
    {
        DbCompParm hourEarlier = blank("input2");
        hourEarlier.setDeltaT(-3600);
        DbComputation comp = comp(input("input1", "Stage", "raw"), hourEarlier);
        comp.setProperty("input2_MISSING", "ignore");

        DbComputation concrete = DbCompResolver.makeConcrete(tsdb, tsDai, STAGE, comp, true);

        assertEquals(STAGE.getKey(), boundTo(concrete, "input2"));
    }

    private static DbComputation comp(DbCompParm... parms)
    {
        DbComputation comp = new DbComputation(DbKey.createDbKey(10), "Group comp");
        for (DbCompParm parm : parms)
        {
            comp.addParm(parm);
        }
        return comp;
    }

    private static DbCompParm input(String role, String param, String version)
    {
        DbCompParm parm = new DbCompParm(role, DbKey.NullKey, "1Hour", "Inst.0." + version, 0);
        parm.setAlgoParmType("i");
        parm.setDataType(new DataType(Constants.datatype_CWMS, param));
        return parm;
    }

    /** As stored for an input that was left empty in the editor. */
    private static DbCompParm blank(String role)
    {
        DbCompParm parm = new DbCompParm(role, DbKey.NullKey, null, "..", 0);
        parm.setAlgoParmType("i");
        return parm;
    }

    private static DbKey boundTo(DbComputation comp, String role)
    {
        return comp.getParm(role).getSiteDataTypeId();
    }

    private static void assertUnassigned(DbComputation comp, String role)
    {
        assertTrue(DbKey.isNull(boundTo(comp, role)), () -> role + " was bound to " + boundTo(comp, role));
    }

    private static TimeSeriesIdentifier tsid(long key, String uniqueString)
    {
        CwmsTsId tsid = new CwmsTsId();
        tsid.setUniqueString(uniqueString);
        tsid.setKey(DbKey.createDbKey(key));
        tsid.setStorageUnits("ft");
        return tsid;
    }
}
