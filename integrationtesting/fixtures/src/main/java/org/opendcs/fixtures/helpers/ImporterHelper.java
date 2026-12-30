package org.opendcs.fixtures.helpers;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.TimeZone;
import java.util.regex.Pattern;

import decodes.cwms.CwmsTimeSeriesDb;
import decodes.cwms.rating.CwmsRatingDao;
import decodes.db.Constants;
import decodes.db.Site;
import decodes.db.SiteName;
import decodes.tsdb.BadTimeSeriesException;
import decodes.tsdb.CTimeSeries;
import decodes.tsdb.DbCompParm;
import decodes.tsdb.DbComputation;
import decodes.tsdb.DbIoException;
import decodes.tsdb.ImportComp;
import decodes.tsdb.NoSuchObjectException;
import decodes.tsdb.TimeSeriesDb;
import decodes.tsdb.TimeSeriesIdentifier;
import decodes.tsdb.TsImporter;
import decodes.tsdb.TsdbException;
import decodes.util.DecodesSettings;
import decodes.util.TSUtil;
import ilex.util.FileUtil;
import opendcs.dai.ComputationDAI;
import opendcs.dai.SiteDAI;
import opendcs.dai.TimeSeriesDAI;
import org.opendcs.database.api.DataTransaction;
import org.opendcs.database.api.OpenDcsDataException;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.fixtures.Programs;
import org.opendcs.fixtures.spi.Configuration;
import org.opendcs.util.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.security.SystemExit;

import hec.data.RatingException;

public class ImporterHelper
{
	private static final Logger log = LoggerFactory.getLogger(ImporterHelper.class);
	static final Pattern comps = Pattern.compile("Comps");
	private final TimeSeriesDb tsDb;
	private final EnvironmentVariables environment;
	private final SystemExit exit;
	private final Configuration configuration;

	public ImporterHelper(TimeSeriesDb tsDb, Configuration configuration, EnvironmentVariables environment, SystemExit exit)
	{
		this.tsDb = tsDb;
		this.environment = environment;
		this.exit = exit;
		this.configuration = configuration;
	}

	public ImportResults doImport(File test, File comp, TsImporter importer)
	{
		ImportResults.Builder results = new ImportResults.Builder();
        File[] testFiles = test.listFiles();
        for (File comp_data : testFiles)
		{
			String name = comp_data.getName();
			if (name.contains(".config"))
			{
				handleConfig(comp_data);
			}
			else if (name.endsWith(".sql"))
			{
				handleSql(comp_data);
			}
		}

		try
		{
			// Load the time series first. ImportComp resolves each computation parameter by
			// looking up its time series, so importing the computation before the time series
			// leaves the parameters unbound and the computation cannot read its inputs.
			final String timeseries = "timeseries";
			results.withInputTsList(loadTSimport(buildFilePath(test.getAbsolutePath(), timeseries, "inputs"), importer));
			results.withOutputTsList(loadTSimport(buildFilePath(test.getAbsolutePath(), timeseries, "outputs"), importer));
			results.withImportedTsList(loadTSimport(buildFilePath(test.getAbsolutePath(), timeseries, "expectedOutputs"), importer));

			loadRatingimport(buildFilePath(test.getAbsolutePath(), "rating"));
			loadScreenings(buildFilePath(test.getAbsolutePath(), "screenings"));
		}
		catch(Exception ex)
		{
			String msg = "Error loading TS/Rating/Screenings";
			log.atError().setCause(ex).log(msg);
			throw new ImportException(msg, ex);
		}

        if (importComputations(testFiles))
        {
			DbComputation testComp = null;
			try (ComputationDAI compdao = tsDb.makeComputationDAO())
			{
				testComp = compdao.getComputationByName(test.getName()+comp.getName());
				results.withTsCompIds(testComp.getId().getValue());
			}
			catch (NoSuchObjectException | DbIoException ex)
			{
				String msg = String.format("Error getting Computation: %s%s", test.getName(), comp.getName());
				log.atError().setCause(ex).log(msg);
				throw new ImportException(msg, ex);
			}
		}
		return results.build();
	}

    /** Import all computation definitions after their time series are available. */
    public boolean importComputations(File[] testFiles)
    {
        List<String> files = Arrays.stream(testFiles)
                .filter(File::isFile)
                .filter(file -> file.getName().endsWith("Comp.xml"))
                .map(File::getAbsolutePath)
                .sorted()
                .toList();
        if (files.isEmpty())
        {
            return false;
        }

        log.info("Importing computations from {}", files);
        new ImportComp(tsDb, true, false, files).runApp();
        return true;
    }

	private void handleConfig(File compData)
	{
		log.info("Has config: {}", compData.getAbsolutePath());
		try
		{
			TestConfig.read(compData).assumeEnabledForCurrentEngine();
		}
		catch (IOException ex)
		{
			String msg = String.format("Error reading config file: %s", compData.getAbsolutePath());
			log.atError().setCause(ex).log(msg);
			throw new ImportException(msg, ex);
		}
	}

	private void handleSql(File compData)
	{
		log.info("Found SQL file: {}", compData.getAbsolutePath());
		try
		{
			executeSqlFile(configuration.getOpenDcsDatabase(), compData);
		}
		catch (Throwable ex)
		{
			String msg = String.format("Error executing SQL file: %s", compData.getAbsolutePath());
			log.atError().setCause(ex).log(msg);
			throw new ImportException(msg, ex);
		}
	}

	public TsImporter buildTsImporter(TimeSeriesDAI tsDao, SiteDAI siteDAO)
	{
		DecodesSettings settings = DecodesSettings.instance();
		return new TsImporter(TimeZone.getTimeZone("UTC"), settings.siteNameTypePreference, tsIdStr ->
		{
			try
			{
				return tsDao.getTimeSeriesIdentifier(tsIdStr);
			}
			catch(DbIoException | NoSuchObjectException ex)
			{
				log.warn("No existing time series. Will attempt to create.");

				try
				{
					TimeSeriesIdentifier tsId = tsDb.makeEmptyTsId();
					tsId.setUniqueString(tsIdStr);
					Site site = tsDb.getSiteById(siteDAO.lookupSiteID(tsId.getSiteName()));
					if(site == null)
					{
						site = new Site();
						site.addName(new SiteName(site, Constants.snt_CWMS, tsId.getSiteName()));
						siteDAO.writeSite(site);
					}
					tsId.setSite(site);

					log.info("Calling createTimeSeries");
					tsDao.createTimeSeries(tsId);
					log.info("After createTimeSeries, ts key = {}", tsId.getKey());
					return tsId;
				}
				catch(DbIoException | NoSuchObjectException | BadTimeSeriesException ex2)
				{
					ex2.addSuppressed(ex);
					throw new DbIoException(String.format("No such time series and cannot create for '%s'", tsIdStr), ex2);
				}
			}
		});
	}

	public static String buildFilePath(String... parts)
	{
		// Start with the first part
		Path path = Paths.get(parts[0]);

		// Append all the other parts using resolve() so it's platform independent
		for (int i = 1; i < parts.length; i++)
		{
			path = path.resolve(parts[i]);
		}

		// Return the platform-specific path as a string
		return path.toString();
	}

	public void loadScreenings(String screeningsFile) throws Exception
	{
		File folderTS = new File(screeningsFile);
		if (!folderTS.exists())
		{
			return;
		}
		File logFile = new File(configuration.getUserDir().getParentFile(), "screenings-import-"+ folderTS.getName()+".log");
		Programs.ImportScreenings(logFile, configuration.getPropertiesFile(), environment, exit, screeningsFile);
	}

	public List<CTimeSeries> loadTSimport(String folderTSstr, TsImporter importer)
			throws Exception
	{
		File folderTS = new File(folderTSstr);
		ArrayList<CTimeSeries> fullTs = new ArrayList<>();
		if (!folderTS.exists())
		{
			return fullTs;
		}
		for (File tsfiles : folderTS.listFiles())
		{
			String relativePath = "Comps"+tsfiles.getAbsolutePath().split(comps.pattern())[1];
			try(TimeSeriesDAI tsDao = tsDb.makeTimeSeriesDAO();
				InputStream inputStream = TestResources.getResourceAsStream(configuration, relativePath))
			{
				Collection<CTimeSeries> allTs = importer.readTimeSeriesFile(inputStream);
				for (CTimeSeries tsIn: allTs)
				{
					String originalUnits = tsIn.getUnitsAbbr();
					log.info("load: {}", tsIn.getDisplayName());
					log.info("Saving {}", tsIn.getTimeSeriesIdentifier());

					tsDao.saveTimeSeries(tsIn);
					Result<TimeSeriesIdentifier, TsdbException> tsIdSavedResult = tsDao.findTimeSeriesIdentifier(tsIn.getTimeSeriesIdentifier().getUniqueString());
					if (!tsIdSavedResult.isSuccess())
					{
						TsdbException ex = tsIdSavedResult.failure();
							log.error("Failed to save time series: {}", tsIn.getTimeSeriesIdentifier().getUniqueString(), ex);
						throw ex;
					}
					TSUtil.convertUnits(tsIn, originalUnits);
				}
				fullTs.addAll(allTs);
			}
		}
		return fullTs;
	}

	public void loadRatingimport(String folderRatingStr)
	{
		File folderTS = new File(folderRatingStr);
		if (!folderTS.exists())
			return;
		try (CwmsRatingDao crd = new CwmsRatingDao((CwmsTimeSeriesDb) tsDb))
		{
			crd.setUseReference(false);
			for (File tsfiles : folderTS.listFiles())
			{
				try
				{
					String xml = FileUtil.getFileContents(tsfiles);
					crd.importXmlToDatabase(xml);
				}
				catch(IOException | RatingException ex)
				{
					String msg = String.format("Error importing rating file: %s", tsfiles.getAbsolutePath());
					throw new ImportException(msg, ex);
				}
			}
		}
	}

	/**
	 * Execute SQL file in the database for test setup
	 * @param sqlFile The SQL file to execute
	 */
	public void executeSqlFile(OpenDcsDatabase db, File sqlFile)
	{
		if(db == null)
		{
			log.warn("OpenDcsDatabase not available, skipping SQL file execution: {}", sqlFile.getName());
			return;
		}

		try
		{
			// Read the SQL file content
			String sqlContent = new String(Files.readAllBytes(sqlFile.toPath()), StandardCharsets.UTF_8);

			// Replace office ID placeholder if this is a CWMS database
			if(tsDb instanceof CwmsTimeSeriesDb cwmsDb)
			{
				String officeId = cwmsDb.getDbOfficeId();
				sqlContent = sqlContent.replace("DEFAULT_OFFICE", officeId);
			}

			// Execute the SQL using a transaction
			try(DataTransaction tx = db.newTransaction();
				Connection conn = tx.connection(Connection.class)
					.orElseThrow(() -> new RuntimeException("JDBC Connection not available in this transaction.")))
			{
				// Use CallableStatement to execute the SQL (handles PL/SQL blocks properly)
				try(CallableStatement stmt = conn.prepareCall(sqlContent))
				{
					log.info("Executing SQL from file: {}", sqlFile.getName());
					String logString = sqlContent.substring(0, Math.min(200, sqlContent.length()));
					log.debug("SQL Content: {}...", logString);
					stmt.execute();
				}
				log.info("Successfully executed SQL file: {}", sqlFile.getName());
			}
		}
		catch(SQLException | OpenDcsDataException | IOException ex)
		{
			log.error("Failed to execute SQL file " + sqlFile.getName() + ": " + ex.getMessage(), ex);
			// Don't fail the test, just log the error
		}
	}

	/**
	 * The database behind this helper. Configuration#getOpenDcsDatabase declares Throwable, so
	 * it is boxed here rather than pushed onto every caller, which would either widen their
	 * signatures or have them catch Throwable and swallow real assertion failures with it.
	 */
	private OpenDcsDatabase database()
	{
		try
		{
			return configuration.getOpenDcsDatabase();
		}
		catch (Throwable ex)
		{
			throw new ImportException("Unable to get the OpenDCS database.", ex);
		}
	}

	/**
	 * Reads a computation back from the database and returns the parameter record for one of
	 * its roles, or null if it has none.
	 */
	public DbCompParm readCompParm(String compName, String role)
	{
		try (ComputationDAI compDao = tsDb.makeComputationDAO())
		{
			return compDao.getComputationByName(compName).getParm(role);
		}
		catch (DbIoException | NoSuchObjectException ex)
		{
			throw new ImportException("Unable to read back role " + role + " of " + compName, ex);
		}
	}

	/**
	 * Counts the role's cp_comp_ts_parm records that hold nothing that could resolve to a time
	 * series and have a TABLE_SELECTOR that is not null, which a parameter object cannot show.
	 * The TABLE_SELECTOR matters because ParmRef.getDescription() dereferences it and
	 * addTsToParmRef builds the message whether or not debug logging is enabled, so a null there
	 * fails the computation for reasons unrelated to the role.
	 */
	public int countUnconfiguredRoleRecords(String compName, String role)
	{
		final String sql = "select count(*) from cp_comp_ts_parm "
			+ " where computation_id = (select computation_id from cp_computation "
			+ "                          where computation_name = ?)"
			+ "   and algo_role_name = ?"
			+ "   and site_datatype_id is null and site_id is null and datatype_id is null"
			+ "   and table_selector is not null";

		try (DataTransaction tx = database().newTransaction();
			Connection conn = tx.connection(Connection.class)
				.orElseThrow(() -> new ImportException(
					"JDBC Connection not available in this transaction."));
			PreparedStatement count = conn.prepareStatement(sql))
		{
			count.setString(1, compName);
			count.setString(2, role);
			try (ResultSet rs = count.executeQuery())
			{
				return rs.next() ? rs.getInt(1) : 0;
			}
		}
		catch (SQLException | OpenDcsDataException ex)
		{
			throw new ImportException("Unable to check the record for role " + role + " of "
				+ compName, ex);
		}
	}

	public static class ImportException extends RuntimeException
	{
		public ImportException(String message)
		{
			super(message);
		}

		public ImportException(String message, Throwable cause)
		{
			super(message, cause);
		}
	}
}
