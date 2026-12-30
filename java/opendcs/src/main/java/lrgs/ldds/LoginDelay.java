/*
* Where Applicable, Copyright 2025 OpenDCS Consortium and/or its contributors
*
* Licensed under the Apache License, Version 2.0 (the "License"); you may not
* use this file except in compliance with the License. You may obtain a copy
* of the License at
*
*   http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
* WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
* License for the specific language governing permissions and limitations
* under the License.
*/
package lrgs.ldds;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Slows down password guessing. After several failed logins from an address,
 * logins from it take turns, with a delay between them. A correct password still
 * works after the wait. Failures are not counted by user name, because then
 * anyone could delay another user. The counts are only kept in memory.
 */
class LoginDelay
{
	/** Failed logins from an address before there is a delay. */
	static final int FREE_FAILURES = 5;
	/** An address is forgotten this long after its last failure. */
	static final long FORGET_MSEC = 10 * 60000L;
	/** Refuse a login that would wait longer. Clients stop waiting after 60 seconds. */
	static final long MAX_WAIT_MSEC = 30000L;
	/** Limits memory use. The address with the oldest failure is dropped first. */
	private static final int MAX_ADDRESSES = 10000;

	private static class Failures
	{
		int count = 0;
		long last;
		/** Time of the next turn to log in. */
		long next;
	}

	private final Map<String, Failures> addresses = new LinkedHashMap<>();
	private final LongSupplier clock;

	/** @param clock supplies a time in milliseconds that never goes back. */
	LoginDelay(LongSupplier clock)
	{
		this.clock = clock;
	}

	/**
	 * Take the next turn to log in from an address. Call before checking the password.
	 * @param delay milliseconds between turns, or 0 for no delay.
	 * @return milliseconds to wait, or -1 to refuse because too many are waiting.
	 */
	synchronized long takeTurn(InetAddress address, long delay)
	{
		long now = clock.getAsLong();
		Failures failures = addresses.get(key(address));
		if (delay <= 0 || failures == null || failures.count < FREE_FAILURES || now - failures.last >= FORGET_MSEC)
		{
			return 0;
		}

		long turn = Math.max(now, failures.next);
		if (turn - now > MAX_WAIT_MSEC)
		{
			return -1;
		}
		failures.next = turn + delay;
		return turn - now;
	}

	/**
	 * Count a failed login. A correct password does not clear the count, or a
	 * user could clear it to keep guessing the passwords of others.
	 * @param delay milliseconds between turns.
	 * @return true if this is the failure that starts the delay.
	 */
	synchronized boolean failed(InetAddress address, long delay)
	{
		long now = clock.getAsLong();
		Failures failures = addresses.remove(key(address));
		if (failures == null || now - failures.last >= FORGET_MSEC)
		{
			failures = new Failures();
		}
		failures.last = now;
		failures.count++;
		if (failures.count == FREE_FAILURES)
		{
			failures.next = now + delay;
		}

		addresses.put(key(address), failures); // Now the last one to be dropped.
		if (addresses.size() > MAX_ADDRESSES)
		{
			addresses.remove(addresses.keySet().iterator().next());
		}
		return failures.count == FREE_FAILURES;
	}

	/** One IPv6 client usually has a whole /64 network, so count that as one address. */
	private static String key(InetAddress address)
	{
		byte[] bytes = address.getAddress();
		return Arrays.toString(address instanceof Inet6Address ? Arrays.copyOf(bytes, 8) : bytes);
	}
}
