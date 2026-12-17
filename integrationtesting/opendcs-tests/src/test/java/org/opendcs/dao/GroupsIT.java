package org.opendcs.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opendcs.fixtures.OpenDCSTestConfigExtension.setupLog;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.fixtures.AppTestBase;
import org.opendcs.fixtures.Programs;
import org.opendcs.fixtures.annotations.ConfiguredField;
import org.opendcs.fixtures.annotations.EnableIfTsDb;
import org.opendcs.fixtures.helpers.TestResources;

import java.util.List;
import java.util.TimeZone;

import decodes.tsdb.TimeSeriesDb;
import decodes.tsdb.TimeSeriesIdentifier;
import decodes.tsdb.TsImporter;

@EnableIfTsDb
@TestInstance(Lifecycle.PER_CLASS)
class GroupsIT extends AppTestBase
{
    /**
     * basicGroup selects Precip-Cum with ParamType Inst and Duration 0, so of
     * the shared/groups/tsList.tsimport series it keeps every Precip-Cum entry
     * except the 1Day total, regardless of site or version.
     */
    private static final List<String> BASIC_GROUP_MEMBERS = List.of(
        "TESTSITE1.Precip-Cum.Inst.1Hour.0.group-ts",
        "TESTSITE1.Precip-Cum.Inst.1Hour.0.raw",
        "TESTSITE2.Precip-Cum.Inst.1Hour.0.raw",
        "TESTSITE3.Precip-Cum.Inst.1Hour.0.group-ts",
        "TESTSITE4.Precip-Cum.Inst.1Hour.0.group-ts");

    @ConfiguredField
    OpenDcsDatabase db;

    @BeforeAll
    void loadDefinitions() throws Exception
    {
        var tsDb = db.getLegacyDatabase(TimeSeriesDb.class).orElseThrow();
        final TimeZone UTC = TimeZone.getTimeZone("UTC");
        var tsFile = TestResources.getResource(configuration, "shared/groups/tsList.tsimport");
        TsImporter.importTimeSeriesFile(tsDb, tsFile, null, UTC, "CWMS");
        var groupsFile = TestResources.getResource(configuration, "shared/groups/basicGroup.xml");
        Programs.CompImport(setupLog(configuration, "load-groups.log"), configuration.getPropertiesFile(), environment, exit, groupsFile);
    }

    @Test
    void test_basic_group_expansion() throws Exception
    {
        var tsDb = db.getLegacyDatabase(TimeSeriesDb.class).orElseThrow();
        var groupHelper = tsDb.makeGroupHelper();
        try (var groupDao = tsDb.makeTsGroupDAO())
        {
            var basicGroup = groupDao.getTsGroupByName("basicGroup");
            groupHelper.expandTsGroup(basicGroup);

            assertTrue(basicGroup.getIsExpanded());

            assertEquals(BASIC_GROUP_MEMBERS,
                         basicGroup.getExpandedList().stream()
                                   .map(TimeSeriesIdentifier::getUniqueString)
                                   .sorted()
                                   .toList());

            assertFalse(basicGroup.expandedListContains(tsDb.makeTsId("TESTSITE2.Flow.Ave.1Hour.1Hour.group-ts")));
        }

    }
}
