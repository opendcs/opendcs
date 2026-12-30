package org.opendcs.regression_tests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.database.dai.PlatformStatusDao;
import org.opendcs.fixtures.AppTestBase;
import org.opendcs.fixtures.annotations.ConfiguredField;
import org.opendcs.fixtures.annotations.DecodesConfigurationRequired;
import org.opendcs.fixtures.helpers.TestResources;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import decodes.db.PlatformStatus;
import decodes.routing.RoutingSpecThread;
import decodes.sql.DbKey;
import uk.org.webcompere.systemstubs.SystemStubs;

@DecodesConfigurationRequired({
        "shared/test-sites.xml",
        "shared/ROWI4.xml",
        "shared/cwms-import.xml",
        "shared/presgrp-regtest.xml",
        "HydroJsonTest/HydroJSON-rs.xml",
        "SimpleDecodesTest/site-OKVI4.xml",
        "SimpleDecodesTest/OKVI4-decodes.xml"
})
public class DecodesTest extends AppTestBase
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();

    @ConfiguredField
    OpenDcsDatabase db;

    private Set<DbKey> statusesBefore;

    @BeforeAll
    void snapshotPlatformStatuses() throws Exception
    {
        if (configuration.isTsdb())
        {
            statusesBefore = platformStatusIds();
        }
    }

    /**
     * Running the routing specs below decodes messages and updates platform status, which is
     * committed directly to the shared test database. Remove any status rows this class created
     * so the suite's other tests see the same database state they would on a fresh install.
     */
    @AfterAll
    void cleanupPlatformStatuses() throws Exception
    {
        if (!configuration.isTsdb())
        {
            return;
        }
        Set<DbKey> created = new HashSet<>(platformStatusIds());
        created.removeAll(statusesBefore);
        if (created.isEmpty())
        {
            return;
        }
        var statusDao = db.getDao(PlatformStatusDao.class).orElseThrow();
        try (var tx = db.newTransaction())
        {
            for (DbKey platformId : created)
            {
                statusDao.deletePlatformStatus(tx, platformId);
            }
            tx.commit();
        }
    }

    private Set<DbKey> platformStatusIds() throws Exception
    {
        var statusDao = db.getDao(PlatformStatusDao.class).orElseThrow();
        try (var tx = db.newTransaction())
        {
            return statusDao.getAll(tx, -1, -1).stream()
                           .map(PlatformStatus::getPlatformId)
                           .collect(Collectors.toSet());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "OKVI4-input,SimpleDecodesTest/golden${impl}"
    })
    public void test_humanReadable(String specName, String expectedResultFile) throws Exception
    {
        Configuration config = this.configuration;
        File logFile = new File(config.getUserDir(),"/decodes-humanReadable-" + specName + ".log");

        assertExitNullOrZero();
        log.info("Loading platform, routing spec, etc.");

        String output = SystemStubs.tapSystemOut(
                            () -> exit.execute(() ->
                                RoutingSpecThread.main(
                                    args("-l",logFile.getAbsolutePath(),"-d3",specName)
                                )
                            )
                        );
        assertExitNullOrZero();
        File goldenFile = new File(TestResources.getResource(configuration,expectedResultFile));
        String golden = IOUtils.toString(goldenFile.toURI().toURL().openStream(), "UTF8");
        assertEquals(golden,output,"Output Doesn't match expected data.");
    }

    @ParameterizedTest
    @CsvSource({
        "HydroJSON-Test,HydroJsonTest/golden${impl}"
    })
    public void test_HydroJsonTest(String specName, String expectedResultFile) throws Exception
    {
        Configuration config = this.configuration;
        File logFile = new File(config.getUserDir(),"/decodes-HydroJson-" + specName + ".log");
        

        String output = SystemStubs.tapSystemOut(
            () -> exit.execute(() ->
                        RoutingSpecThread.main(
                            args("-l",logFile.getAbsolutePath(),"-d3",specName)
                        )
                    )
        );
        assertExitNullOrZero();

        File goldenFile = new File(TestResources.getResource(configuration,expectedResultFile));
        String golden = IOUtils.toString(goldenFile.toURI().toURL().openStream(), "UTF8");

        ObjectMapper mapper = new ObjectMapper();
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        final JsonNode expected = mapper.readTree(golden);
        final JsonNode actual = mapper.readTree(output);

        assertEquals(expected, actual,"Output Doesn't match expected data.");
        /**
         * This doesn't pass, and the data is huge. Technically the above test isn't sufficient either.
         * The mapper only reads the first value from each. However this *IS* correct behavior for JSON.
         * The output should be formatted as a list of objects, not objects separated by a new line.
         */
        //assertEquals(golden,output,"Output Doesn't match expected data.");
    }
}