package decodes.tsdb;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ComputationAppTest
{
    @Test
    void run_wait_time()
    {
        assertEquals(2000, ComputationApp.parseRunWaitTime(" 2000 "));
        assertEquals(100, ComputationApp.parseRunWaitTime("100"));
        for (String value : new String[] {null, "", "99", "-1", "2 seconds"})
            assertEquals(ComputationApp.DEFAULT_RUN_WAIT_TIME, ComputationApp.parseRunWaitTime(value), value);
    }
}
