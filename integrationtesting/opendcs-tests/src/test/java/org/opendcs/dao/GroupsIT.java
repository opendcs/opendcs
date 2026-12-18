package org.opendcs.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.opendcs.fixtures.OpenDCSTestConfigExtension.setupLog;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.fixtures.AppTestBase;
import org.opendcs.fixtures.Programs;
import org.opendcs.fixtures.annotations.ConfiguredField;
import org.opendcs.fixtures.annotations.EnableIfTsDb;
import org.opendcs.fixtures.helpers.TestResources;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import decodes.decoder.TimeSeries;
import decodes.tsdb.BadTimeSeriesException;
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
        "TESTSITE3.Precip-Cum.Inst.1Hour.0.group-ts",
        "TESTSITE4.Precip-Cum.Inst.1Hour.0.group-ts");

    @ConfiguredField
    TimeSeriesDb tsDb;

    @BeforeAll
    void loadDefinitions() throws Exception
    {
        final TimeZone UTC = TimeZone.getTimeZone("UTC");
        var tsFile = TestResources.getResource(configuration, "shared/groups/tsList.tsimport");
        TsImporter.importTimeSeriesFile(tsDb, tsFile, null, UTC, "CWMS");
        var groupsFile = TestResources.getResource(configuration, "shared/groups/basicGroup.xml");
        Programs.CompImport(setupLog(configuration, "load-groups.log"), configuration.getPropertiesFile(), environment, exit, groupsFile);
    }

    @ParameterizedTest
    @MethodSource("testGroups")
    void test_group_expansion(String groupName, List<String> expectedMembers) throws Exception
    {
        var groupHelper = tsDb.makeGroupHelper();
        try (var groupDao = tsDb.makeTsGroupDAO())
        {
            var group = groupDao.getTsGroupByName(groupName);
            groupHelper.expandTsGroup(group);

            assertTrue(group.getIsExpanded());

            var groupList = group.getExpandedList().stream().map(TimeSeriesIdentifier::getUniqueString).toList();
            
            // We test in both directions to ensure we don't get any straglers
            assertTrue(groupList.containsAll(expectedMembers),
                       () -> "Group does not have all expected members. ExpandedGroup List: "
                          + String.join(",", groupList));
            assertTrue(expectedMembers.containsAll(groupList), 
                        () -> "Group contains members other than the expected."
                        + String.join(",", groupList));
        }

    }

    Stream<Arguments> testGroups()
    {
        var correctDir = new File(TestResources.getResource(configuration, "shared/groups/correct-lists"));
        assumeTrue(correctDir.exists());

        ArrayList<Arguments> theList = new ArrayList<>();

        for(var test: correctDir.listFiles(pathname -> pathname.getName().endsWith(".list")))
        {
            var basename = test.getName().replaceAll(".list","");
            var idList = readTsIds(test);
            theList.add(Arguments.of(basename, idList));
        }

        return theList.stream();
    }

    private static List<String> readTsIds(File test)
    {
        final ArrayList<String> ids = new ArrayList<>();
        try
        {
            Files.readAllLines(test.toPath())
                 .forEach(id ->
                {
                    if (id != null && !id.isBlank() && !id.startsWith("#"))
                    {
                        ids.add(id);
                    }
                });
        }
        catch (IOException ex)
        {
            fail("Unable to read group correct list " + test.getAbsolutePath(), ex);
        }
        return ids;
    }
}
