package lrgs.ldds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.InetAddress;

import org.junit.jupiter.api.Test;

class LoginDelayTest
{
    private static final long DELAY = 5000;

    private long now = 0;
    private final LoginDelay logins = new LoginDelay(() -> now);

    @Test
    void delay_after_failures() throws Exception
    {
        fail("10.0.0.1", LoginDelay.FREE_FAILURES - 1);
        assertEquals(0, takeTurn("10.0.0.1"));
        fail("10.0.0.1", 1);

        // Logins at the same time take turns, until the wait is too long.
        for (long wait = DELAY; wait <= LoginDelay.MAX_WAIT_MSEC; wait += DELAY)
        {
            assertEquals(wait, takeTurn("10.0.0.1"));
        }
        assertEquals(-1, takeTurn("10.0.0.1"));
        assertEquals(0, takeTurn("10.0.0.2"));

        now += LoginDelay.MAX_WAIT_MSEC + DELAY;
        assertEquals(0, takeTurn("10.0.0.1"));
        assertEquals(DELAY, takeTurn("10.0.0.1"));

        now = LoginDelay.FORGET_MSEC;
        assertEquals(0, takeTurn("10.0.0.1"));
        assertEquals(0, takeTurn("10.0.0.1"));
    }

    @Test
    void ipv6_network() throws Exception
    {
        fail("2001:db8::1", LoginDelay.FREE_FAILURES);
        assertEquals(DELAY, takeTurn("2001:db8::2"));
        assertEquals(0, takeTurn("2001:db8:0:1::1"));
    }

    private void fail(String address, int times) throws Exception
    {
        for (int i = 0; i < times; i++)
        {
            logins.failed(InetAddress.getByName(address), DELAY);
        }
    }

    private long takeTurn(String address) throws Exception
    {
        return logins.takeTurn(InetAddress.getByName(address), DELAY);
    }
}
