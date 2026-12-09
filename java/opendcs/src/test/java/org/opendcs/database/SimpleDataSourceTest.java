package org.opendcs.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SimpleDataSourceTest
{
    private final SQLException refusal = new SQLException("Listener refused", null, 12516);

    @ParameterizedTest
    @CsvSource({
        "jdbc:oracle:thin:@localhost/example, , 0",
        "jdbc:oracle:thin:@localhost/example, 10, 10",
        "jdbc:postgresql:example, 10, 0"
    })
    void validatesOracleRetryConfiguration(String url, String configuredDelay, int expectedDelay)
    {
        String property = "opendcs.test.oracle.retry12516";
        String previous = System.clearProperty(property);
        try
        {
            if (configuredDelay != null)
            {
                System.setProperty(property, configuredDelay);
            }
            assertEquals(expectedDelay, SimpleDataSource.retryDelaySeconds(url));
        }
        finally
        {
            if (previous == null)
            {
                System.clearProperty(property);
            }
            else
            {
                System.setProperty(property, previous);
            }
        }
    }

    @Test
    void retriesOnceAfterConfiguredDelay() throws SQLException
    {
        AtomicInteger attempts = new AtomicInteger();
        SimpleDataSource.openConnection(() ->
        {
            if (attempts.incrementAndGet() == 1)
            {
                throw refusal;
            }
            return null;
        }, 10, millis -> assertEquals(10_000L, millis));
        assertEquals(2, attempts.get());
    }

    @Test
    void reportsSecondFailure()
    {
        AtomicInteger attempts = new AtomicInteger();
        SQLException secondFailure = new SQLException("Second failure", null, 12516);
        SQLException result = assertThrows(SQLException.class, () -> SimpleDataSource.openConnection(() ->
        {
            throw attempts.incrementAndGet() == 1 ? refusal : secondFailure;
        }, 10, millis -> {}));
        assertSame(secondFailure, result);
        assertEquals(2, attempts.get());
    }

    @ParameterizedTest
    @CsvSource({"0, 12516", "10, 1017"})
    void propagatesFailuresWithoutRetryWhenDisabledOrUnrelated(int delay, int errorCode)
    {
        SQLException failure = new SQLException("Connection failed", null, errorCode);
        assertSame(failure, assertThrows(SQLException.class,
            () -> SimpleDataSource.openConnection(() -> { throw failure; }, delay,
                millis -> { throw new AssertionError("Unexpected retry"); })));
    }
}
