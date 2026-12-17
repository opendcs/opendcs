package org.opendcs.dao;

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

import java.util.TimeZone;

import decodes.tsdb.TimeSeriesDb;
import decodes.tsdb.TsImporter;

@EnableIfTsDb
@TestInstance(Lifecycle.PER_CLASS)
class GroupsIT extends AppTestBase
{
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

            assertFalse(basicGroup.expandedListContains(tsDb.makeTsId("TESTSITE2.Flow.Ave.1Hour.1Hour.group-ts")));
        }

    }
}
