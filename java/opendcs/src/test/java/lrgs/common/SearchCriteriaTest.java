package lrgs.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import lrgs.ldds.DdsVersion;

public class SearchCriteriaTest
{
    private SearchCriteria sc;

    @BeforeEach
    public void setup() throws Exception
    {
        sc = new SearchCriteria();
        sc.parityErrors = SearchCriteria.EXCLUSIVE;
        sc.DapsStatus = SearchCriteria.YES;
        sc.DcpNames = new ArrayList<>();
        sc.DcpNames.add("TEST1");
        sc.DcpNames.add("TEST2");
        sc.DcpNames.add("Test with spaces");
        sc.spacecraft = SearchCriteria.SC_EAST;
    }

    @Test
    public void test_copy() throws Exception
    {
        final SearchCriteria sc = new SearchCriteria();
        final SearchCriteria scCopy = new SearchCriteria(sc);
        final String scString = sc.toString(DdsVersion.version_14);
        final String scCopyString = scCopy.toString(DdsVersion.version_14);
        assertEquals(scString, scCopyString, "Criteria copy did not copy all elements.");
    }

    @Test
    public void test_write_to_disk_and_readback() throws Exception
    {
        final File critFile = File.createTempFile("dcstest", ".crit");
        critFile.deleteOnExit();
        sc.saveFile(critFile);

        final SearchCriteria scFile = new SearchCriteria(critFile);
        final String scMemoryStr = sc.toString(DdsVersion.version_14);
        final String scFileStr = scFile.toString(DdsVersion.version_14);
        assertEquals(scMemoryStr, scFileStr, "File was not saved or read back correctly.");
    }

    @Test
    public void test_high_channel() throws Exception
    {
        sc.parseFile(new StringReader("CHANNEL: &540\nCHANNEL: |566\n"));
        assertArrayEquals(new int[] {540 | SearchCriteria.CHANNEL_AND, 566}, sc.channels);
        final String saved = sc.toString();
        assertTrue(saved.contains("CHANNEL: &540") && saved.contains("CHANNEL: |566"), saved);
    }

    @Test
    public void test_channels_read_back() throws Exception
    {
        // Consecutive channels are saved as a range, others one at a time.
        for (String channels : new String[] {"CHANNEL: 5-7\n", "CHANNEL: &5\nCHANNEL: &6\nCHANNEL: &9\n"})
        {
            final SearchCriteria original = new SearchCriteria();
            original.parseFile(new StringReader(channels));
            assertEquals(3, original.channels.length);
            final SearchCriteria readBack = new SearchCriteria();
            readBack.parseFile(new StringReader(original.toString()));
            assertArrayEquals(original.channels, readBack.channels);
        }
    }

    @Test
    public void test_channel_limit() throws Exception
    {
        sc.parseFile(new StringReader("CHANNEL: 1-2048\n"));
        assertEquals(2048, sc.channels.length);

        // One large range, and small ranges that add up.
        for (String channels : new String[] {"CHANNEL: 1-2049\n", "CHANNEL: 1-1024\nCHANNEL: 1-1024\nCHANNEL: 5\n"})
        {
            final SearchCriteria tooMany = new SearchCriteria();
            assertThrows(SearchSyntaxException.class, () -> tooMany.parseFile(new StringReader(channels)));
        }
    }

    @Test
    public void test_time_evaluation() throws Exception
    {
        sc.setLrgsSince("now - 1 day");
        sc.setLrgsUntil("now");
        final Date since = sc.evaluateLrgsSinceTime();
        int millisPerDay = 86400*1000;
        int millisPerHour = 3600*1000;
        int millisTolerance= 2000;
        final Date nowMinus1Day = new Date(System.currentTimeMillis()-millisPerDay);
        assertTrue(Math.abs(since.getTime() - nowMinus1Day.getTime()) < (millisPerHour+millisTolerance), "since time not within reasonable deviation.");
        final Date now = new Date();
        final Date evalNow = sc.evaluateLrgsUntilTime();
        assertTrue(Math.abs(now.getTime() - evalNow.getTime())< millisTolerance, "until time not within reasonable deviation.");

    }
}
