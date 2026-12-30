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

import java.io.File;
import java.io.IOException;
import java.util.StringTokenizer;
import java.util.TimeZone;

import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import java.util.Date;
import java.util.NoSuchElementException;
import java.text.SimpleDateFormat;
import java.text.ParseException;

import ilex.util.EnvExpander;
import ilex.util.PasswordFile;
import ilex.util.PasswordFileEntry;
import ilex.util.TextUtil;
import lrgs.common.*;
import lrgs.apiadmin.AuthenticatorString;
import lrgs.db.DbPasswordFile;
import lrgs.db.DdsConnectionStats;
import lrgs.db.LrgsDatabase;
import lrgs.db.LrgsDatabaseThread;
import lrgs.ddsserver.DdsServer;
import lrgs.lrgsmain.LrgsConfig;

/**
This class handles the authenticated hello message on the server side.
*/
public class CmdAuthHello extends LddsCommand
{
	private static final Logger log = OpenDcsLoggerFactory.getLogger();
	private static final LoginDelay LOGIN_DELAY = new LoginDelay(() -> System.nanoTime() / 1000000L);

	/** The user name */
	String username;

	/** time string supplied by client */
	String timestr;

	/** authenticator supplied by client */
	String authenticator;

	/** Unchangable password file name on the server machine. */
	public static final String LRGS_PASSWORD_FILE_NAME = 
		"$LRGSHOME/.lrgs.passwd";

	/** Unchangable local password file name on the server machine. */
	public static final String LRGS_LOCAL_PASSWORD_FILE_NAME = 
		"$LRGSHOME/.lrgs.passwd.local";

	/** Alternate directory for the password file. */
	public static final String ALT_LRGS_PASSWORD_FILE_NAME = "~/.lrgs.passwd";

	/** User name, and also the password, of the account included in earlier releases. */
	private static final String DEFAULT_ADMIN = "lrgsadmin";

	/** Maximum allowable clock difference: 20 min. */
	public static final long MAX_CLOCK_DIFF = (20L * 60L * 1000L);

	private String ddsVersion = null;

	private SimpleDateFormat goesDateFormat;

	/**
	  Create a new 'AuthHello' request with the specified user name.
	  @param data body of the request from client.
	*/
	public CmdAuthHello(byte data[])
	{
		String args = new String(data, 0, 
			(data[data.length-1] == (byte)0) ? data.length-1 : data.length);

		goesDateFormat = new SimpleDateFormat("yyDDDHHmmss");
		TimeZone jtz = TimeZone.getTimeZone("UTC");
		goesDateFormat.setTimeZone(jtz);

		StringTokenizer st = new StringTokenizer(args);

		username = null;
		timestr = null;
		authenticator = null;

		try
		{
			username = st.nextToken();
			timestr = st.nextToken();
			authenticator = st.nextToken();
			if (st.hasMoreTokens())
				ddsVersion = st.nextToken();

			log.debug("Received {} {}", this, (ddsVersion==null ? "" : (" dds="+LddsUser.printable(ddsVersion))));
		}
		catch(NoSuchElementException ex)
		{
			log.atWarn().setCause(ex).log("Invalid arguments in AuthHello message '{}'", LddsUser.printable(args));
		}
	}

	/** @return "CmdAuthHello"; */
	public String cmdType()
	{
		return "CmdAuthHello";
	}

	/**
	  Attach to LRGS as the specified user.
	  Throw IllegalArgumentException if the username is unknown or if
	  user is already connected and multiple connections are disallowed.
	  @param ldds the server thread object
	  @throws UnknownUserException if the user is not known.
	  @throws AuthFailedException if authentication or authorization fails.
	*/
	public int execute(LddsThread ldds)
		throws ArchiveException, IOException
	{
		log.debug("AuthHello execute for client {}", ldds.getClientName());

		if (username == null || timestr == null || authenticator == null)
		{
			log.warn("Received AuthHello missing required args from client {}", ldds.getClientName());
			throw new UnknownUserException("AuthHello missing required arguments", true);
		}

		try { LddsUser.checkName(username); }
		catch(UnknownUserException ex)
		{
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_BAD_USERNAME);
			ldds.statLogger.incrBadUsernames();
			log.warn("Refusing AuthHello from {}: {}", ldds.getClientName(), ex.getMessage());
			throw ex;
		}

		long mt = 0;
		try
		{
			Date d = goesDateFormat.parse(timestr);
			mt = d.getTime();
		}
		catch(ParseException pe)
		{
			log.warn("Received AuthHello with invalid time format '{}' from user {} at {}",
					 LddsUser.printable(timestr), username, ldds.getHostName());
			throw new LddsRequestException(toString()
				+ ", invalid time format '" + timestr 
				+ "', must be YYDDDHHMMSS", 
				LrgsErrorCode.DDDSAUTHFAILED, true, pe);
		}

		// Verify that time is within 20 minutes.
		long diff = System.currentTimeMillis() - mt;
		if (diff < 0) 
			diff = -diff;
		if (diff > MAX_CLOCK_DIFF)
		{
			log.warn("Received AuthHello with clockdiff = {} seconds from client {}@{}",
					 (diff/1000L), username, ldds.getHostName());
			throw new LddsRequestException(toString()
				+ ", time stamp difference too large ("
				+ (diff/1000L) + " seconds)",
				LrgsErrorCode.DDDSAUTHFAILED, true);
		}

		waitForTurn(ldds);

		PasswordFileEntry pfe;
		try { pfe = getPasswordFileEntry(username); }
		catch(UnknownUserException ex)
		{
			countFailedLogin(ldds);
			log.atWarn()
			   .setCause(ex)
			   .log("Received AuthHello with bad username '{}' from host {}", username, ldds.getHostName());
			ldds.myStats.setSuccessCode(ldds.myStats.SC_BAD_USERNAME);
			ldds.statLogger.incrBadUsernames();
			ex.setHangup(true);
			throw ex;
		}

		// Make sure this user has the 'dds' role defined.
		if (!pfe.isRoleAssigned("dds"))
		{
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_NO_DDS_PERM);
			String msg = "Rejecting connection from user '" + username 
				+ "' -- does not have permission to use DDS";
			throw new AuthFailedException(msg);
		}

		// The stored hash is the secret that both sides use to build the authenticator.
		// With no password assigned there is no secret, so there is nothing to compare to.
		// The same is true of the default password in earlier releases, because it is published.
		boolean isAssigned = pfe.isPasswordAssigned();
		if (!isAssigned || (DEFAULT_ADMIN.equals(username) && pfe.matchesPassword(DEFAULT_ADMIN)))
		{
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_BAD_PASSWORD);
			ldds.myStats.setUserName(username);
			ldds.statLogger.incrBadPasswords();
			log.warn("Rejecting connection from user '{}' -- {}. Use editPasswd on this server to set a password. Client {}",
					 username, isAssigned ? "the default password is not allowed" : "no password is assigned",
					 ldds.getClientName());
			countFailedLogin(ldds);
			throw new LddsRequestException("Bad password", LrgsErrorCode.DDDSAUTHFAILED, true);
		}
		
		// LddsUser ctor will throw UnknownUserException if no sandbox dir.
		boolean isLocal = TextUtil.str2boolean(pfe.getProperty("local"));
		LrgsConfig cfg = LrgsConfig.instance();
		String userRoot = isLocal ? cfg.ddsUserRootDirLocal : cfg.ddsUserRootDir;
		LddsUser user = new LddsUser(username, userRoot);
		if (ddsVersion != null)
			user.setClientDdsVersion(ddsVersion);

		// Construct an authenticator & compare to the one passed.
		AuthenticatorString authstr = null;
		int timet;
		String constructed = "";
		String algo = AuthenticatorString.ALGO_SHA256;
		try
		{
			timet = (int)(mt/1000);
			authstr = new AuthenticatorString(timet, pfe, algo);
			constructed = authstr.getString();
			if (!constructed.equals(authenticator))
			{
				// No match with SHA-256, Try again with SHA.
				authstr = new AuthenticatorString(timet, pfe, algo = AuthenticatorString.ALGO_SHA);
				constructed = authstr.getString();
			}
		}
		catch (java.security.NoSuchAlgorithmException nsae)
		{
			throw new LddsRequestException(algo + " not supported in JVE",
				LrgsErrorCode.DDDSINTERNAL, true, nsae);
		}

		if (!constructed.equals(authenticator))
		{
			// Didn't match either SHA256 or SHA.
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_BAD_PASSWORD);
			ldds.myStats.setUserName(username);
			ldds.statLogger.incrBadPasswords();
			log.warn(" Rejecting connection from user '{}' -- bad password used from client {}",
					 username, ldds.getClientName());
			countFailedLogin(ldds);
			
			// If this is the 3rd consecutive bad password, suspend account for 30 sec.
			if (LrgsConfig.instance().getPasswordChecker() != null)
			{
				LrgsDatabaseThread ldt = LrgsDatabaseThread.instance();
				if (ldt != null)
				{
					LrgsDatabase lrgsDb = ldt.getLrgsDb();
					if (lrgsDb != null)
					{
						if (lrgsDb.getNumConsecutiveBadPasswords(username) == 4)
						{
							log.warn("User '{}' -- 5 consecutive bad passwords. " +
									 "Account will be suspended for 5 minutes.", username);
							user.suspendUntil(new Date(System.currentTimeMillis() + 5*60000L));
						}
					}
				}
			}
			throw new LddsRequestException("Bad password", LrgsErrorCode.DDDSAUTHFAILED, true);
		}
		
		// If I get to here, it means the constructed authenticator matched what the user sent.
		if (algo == AuthenticatorString.ALGO_SHA && LrgsConfig.instance().reqStrongEncryption)
		{
			// The match was with SHA, but this server requires SHA256.
			if (ldds.secondAuthAttempt)
			{
				ldds.myStats.setSuccessCode(DdsConnectionStats.SC_BAD_PASSWORD);
				ldds.myStats.setUserName(username);
				ldds.statLogger.incrBadPasswords();
				log.warn("Rejecting connection from user '{}' -- bad password used from client {}",
						 username, ldds.getClientName());
				throw new LddsRequestException("Server requires SHA-256.", LrgsErrorCode.DDDSAUTHFAILED, true);
			}
			else // Allow them to try again with SHA-256
			{
				log.warn("Received SHA auth from user '{}' -- but this server requires SHA-256. {}",
						 username, ldds.getClientName());
				ldds.secondAuthAttempt = true;
				throw new LddsRequestException("Server requires SHA-256.", LrgsErrorCode.DSTRONGREQUIRED, false);
			}
		}

		// If I get to here, the user is authenticated, wither with SHA-256 or SHA.
		if (algo == AuthenticatorString.ALGO_SHA256)
		{
			try
			{
				if (ddsVersion != null)
				{
					int dv = Integer.parseInt(ddsVersion);
					// TODO: Should we check for version number >= 13, or is there
					// any harm in letting earlier versions go as long as they support
					// proper authentication?
				}
			}
			catch(NumberFormatException ex)
			{
				throw new LddsRequestException("Protocol Error",
					LrgsErrorCode.DDDSAUTHFAILED, true, ex);
			}
		}
		
		// Some users are restricted by IP Address
		checkValidIpAddress(pfe, ldds, username);

		user.isAuthenticated = true;
		user.setLocal(isLocal);
		try
		{
			// Session key will use the same algorithm as selected above.
			user.setSessionKey(AuthenticatorString.makeAuthenticator(
				authstr.getString().getBytes(), pfe.getShaPassword(), timet, algo));
			user.isAdmin = pfe.isRoleAssigned("admin");
			if (!isLocal && cfg.localAdminOnly)
				user.isAdmin = false;
		}
		catch (java.security.NoSuchAlgorithmException nsae)
		{
			// Can't happen if we got this far!
			log.atError().setCause(nsae).log("Error that should not happen has.");
		}
		
		String x = pfe.getProperty("disableBackLinkSearch");
		if (x == null)
			x = pfe.getProperty("forceAscending");
		if (x != null)
			user.setDisableBackLinkSearch(TextUtil.str2boolean(x));
		x = pfe.getProperty("goodOnly");
		if (x != null)
			user.setGoodOnly(TextUtil.str2boolean(x));

		// Callback to thread to attach to LRGS as this user.
		ldds.attachLrgs(user);

		getDcpLimit(pfe, ldds);
		
		// OpenDCS 6.2 NOAA enhancements for suspending an account.
		if (user.isSuspended())
		{
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_ACCOUNT_SUSPENDED);
			throw new LddsRequestException("Account suspended.", LrgsErrorCode.DDDSAUTHFAILED, true);
		}


		// Echo AuthHELLO with username and proto version as an acknowledgement.
		LddsMessage msg = new LddsMessage(LddsMessage.IdAuthHello, 
			username + " " + timestr + " " + DdsVersion.DdsVersionNum);
		ldds.send(msg);

		if (user.isAdmin)
		{
			log.info("ADMIN authenticated connection from {} (algo={})", ldds.getClientName(), algo);
		}
		else
		{
			log.debug("{} - Successfully authenticated (algo={})!", ldds.getClientName(), algo);
		}
		return 0;
	}

	public static void main(String args[])
		throws Exception
	{
		PasswordFileEntry pfe = getPasswordFileEntry(args[0]);
		if (pfe == null)
			System.out.println("No such user");
		else
			System.out.println(pfe.toString());
	}

	/** After several failed logins from this client's address, wait before checking another password. */
	private static void waitForTurn(LddsThread ldds)
		throws LddsRequestException
	{
		long wait = LOGIN_DELAY.takeTurn(ldds.getSocket().getInetAddress(), failedLoginDelay());
		if (wait == 0)
		{
			return;
		}
		try
		{
			if (wait > 0)
			{
				log.debug("Delaying login from {} for {} ms", ldds.getClientName(), wait);
				Thread.sleep(wait);
				return;
			}
		}
		catch(InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
		throw new LddsRequestException("Too many failed logins from this address. Try again later.",
			LrgsErrorCode.DDDSAUTHFAILED, true);
	}

	private static void countFailedLogin(LddsThread ldds)
	{
		long delay = failedLoginDelay();
		if (LOGIN_DELAY.failed(ldds.getSocket().getInetAddress(), delay) && delay > 0)
		{
			log.warn("{} failed logins from {}. Delaying more logins from this address.",
					 LoginDelay.FREE_FAILURES, ldds.getClientName());
		}
	}

	/** @return milliseconds, or 0 for no delay. */
	private static long failedLoginDelay()
	{
		return LrgsConfig.instance().getDdsFailedLoginDelay() * 1000L;
	}

	/**
	 * Read the password file and extract the entry for the named user.
	 * @param user the user to search for. Check a name from a client before this,
	 *  because it is logged.
	 * @return the PasswordFileEntry for the named user
	 * @throws UnknownUserException if the user cannot be found.
	 */
	public static synchronized PasswordFileEntry getPasswordFileEntry(String user)
		throws UnknownUserException
	{
		LrgsDatabase lrgsDb = LrgsDatabaseThread.instance().getLrgsDb();
		if (lrgsDb != null)
		{
			DbPasswordFile dpf = new DbPasswordFile(null, lrgsDb);
			PasswordFileEntry pfe = dpf.readSingle(user);
			if (pfe != null)
				return pfe;
			// else fall through and try the flat files...
		}
		
		// Read the password file entry for this user.
		String fileNames[] = { LRGS_LOCAL_PASSWORD_FILE_NAME,
			LRGS_PASSWORD_FILE_NAME, ALT_LRGS_PASSWORD_FILE_NAME };
		PasswordFile pf;
		for(String fn : fileNames)
		{
			String pfname = EnvExpander.expand(fn);
			try
			{
				pf = new PasswordFile(new File(pfname));
				pf.read();
				log.debug("Read main password file at {}", pfname);
				PasswordFileEntry pfe = pf.getEntryByName(user);
				if (pfe != null)
				{
					if (fn.equals(LRGS_LOCAL_PASSWORD_FILE_NAME))
					{
						pfe.setProperty("local", "true");
						pfe.setLocal(true);
					}
					return pfe;
				}
				log.debug(" No such user '{}' in file '{}'", user, pfname);
			}
			catch(IOException ioe)
			{
				log.atError().setCause(ioe).log("Cannot read password file '{}'", pfname);
			}
		}
		throw new UnknownUserException("No such user '" + user + "'");
	}

	/**
	 * Checks to see if the user is connecting from a valid IP address if a
	 * restriction is defined for this user.
	 * @throws AuthFailedException if invalid
	 */
	public static void checkValidIpAddress(PasswordFileEntry pfe, 
		LddsThread ldds, String username)
		throws AuthFailedException
	{
		if (pfe == null)
			return; // No restrictions if no entry in password file.

		// Check to see if user is connecting from a valid IP address.
		String addrList = pfe.getProperty("ipaddr");
		if (addrList == null)
			return;

		String sockIpAddr = ldds.getSocket().getInetAddress().getHostAddress();

		StringTokenizer st = new StringTokenizer(addrList, ";");
		boolean matchFound = false;
		while(st.hasMoreTokens())
		{
			String allowedIpAddr = st.nextToken();
			int idx = allowedIpAddr.indexOf('*');
			if (idx != -1)
				allowedIpAddr = allowedIpAddr.substring(0, idx);
			if (sockIpAddr.startsWith(allowedIpAddr))
			{
				matchFound = true;
				break;
			}
		}
		if (!matchFound)
		{
			ldds.myStats.setSuccessCode(DdsConnectionStats.SC_BAD_IP_ADDR);
			String msg = DdsServer.module + " User '" + username +
				"' Attempt to connect from disallowed IP Address ("
				+ sockIpAddr + ")";
			log.warn(msg);
			throw new AuthFailedException(msg);
		}
	}

	public static void getDcpLimit(PasswordFileEntry pfe, LddsThread ldds)
	{
		String dcpLimitStr;
		if (pfe != null
		 && (dcpLimitStr = pfe.getProperty("maxdcps")) != null)
		{
			try { ldds.user.dcpLimit = Integer.parseInt(dcpLimitStr); }
			catch(NumberFormatException ex)
			{
				log.atWarn()
				   .setCause(ex)
				   .log("User '{}' has invalid maxdcps property in the password file. -- no limit will be imposed.",
				   		ldds.getUserName());
				ldds.user.dcpLimit = -1;
			}
		}
		else
			ldds.user.dcpLimit = -1;
	}

	/** @return a string representation for log messages. */
	public String toString()
	{
		return "AuthHello from '" + LddsUser.printable(username) + "'";
	}

	/** @return the code associated with this command. */
	public char getCommandCode() { return LddsMessage.IdAuthHello; }

	public int getDdsVersion()
	{
		return this.ddsVersion != null ? Integer.parseInt(this.ddsVersion) : -1;
	}
}