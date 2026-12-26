/*
* Copyright 2024-2025 OpenDCS Consortium and/or its contributors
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
package org.opendcs.database;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.logging.LogFactory;
import org.flywaydb.core.api.logging.LogLevel;
import org.jdbi.v3.core.Jdbi;
import org.opendcs.spi.database.MigrationProvider;

/**
 * Utility class to handle schema installation and updates in various situations.
 * This class and it's supporting classes <b>may</b> duplicate behavior see in
 * others classes such as the DAO.
 *
 * This is expected for two reasons:
 * 1. Simple demonstration of modernization and newer concepts
 * 2. It's going to be used from the IZPACK installer so we don't want to
 *    depend on the entire OpenDCS install for just a few features.
 */
public final class MigrationManager
{
    private final DataSource ds;
    private final Jdbi jdbi;
    private final FluentConfiguration flywayConfig;
    private final String implementation;
    private final MigrationProvider migrationProvider;


    public MigrationManager(DataSource ds, String implementation) throws NoMigrationProvider
    {
        this.ds = ds;
        this.implementation = implementation;
        this.jdbi = Jdbi.create(ds);
        this.migrationProvider = getProviderFor(implementation,jdbi);
        flywayConfig = Flyway.configure()
                             .loggers("org.opendcs.database.logging.MigrationLogCreator")
                             .dataSource(ds)
                             .schemas(migrationProvider.schemas().toArray(new String[0]))
                             .createSchemas(migrationProvider.createSchemas())
                             .locations("db/"+implementation)
                             .validateMigrationNaming(false)
                             ;
        LogFactory.setLogLevel(LogLevel.DEBUG);
    }

    /**
     * Retrieves the Currently installed flyway history version, tsdb version, and decodes version.
     * @return
     */
    public MigrationInfo[] currentVersion()
    {
        return flywayConfig.placeholders(migrationProvider.getPlaceholderValues())
                           .load()
                           .info()
                           .applied();
    }

    public MigrationInfo[] pendingUpdates()
    {
        return flywayConfig.placeholders(migrationProvider.getPlaceholderValues())
                           .load()
                           .info()
                           .pending();
    }

    /**
     * Retrieve the migration provider so that appropriate values can be set.
     * @return
     */
    public MigrationProvider getMigrationProvider()
    {
        return migrationProvider;
    }

    public void migrate()
    {
        flywayConfig.placeholders(migrationProvider.getPlaceholderValues());
        final boolean baselineOnMigrate =
            Boolean.parseBoolean(System.getProperty("opendcs.flyway.baseline",
                                    System.getProperty("OPENDCS.FLYWAY.BASELINE", // so apparently the CommandLineArgs class upper cases every -D
                                     System.getenv("OPENDCS_FLYWAY_BASELINE"))));
        if (baselineOnMigrate)
        {
            String baselineVersion
                 = migrationProvider.getLegacyVersion(jdbi)
                                    .orElseThrow(
                                    () -> new RuntimeException("Baseline on migrate requested but unable to determine legacy version"));
            flywayConfig.baselineOnMigrate(true).baselineVersion(baselineVersion);
        }

        flywayConfig.load()
                    .migrate();
    }

    public final Jdbi getJdbiHandle()
    {
        return jdbi;
    }

    public void createUser(String username, String password, List<String> roles)
    {
        migrationProvider.createUser(jdbi, username, password, roles);
    }

    public static MigrationProvider getProviderFor(String implementation, Jdbi jdbi) throws NoMigrationProvider
    {
        Objects.requireNonNull(implementation, "An implementation name MUST be provided.");
        ServiceLoader<MigrationProvider> loader = ServiceLoader.load(MigrationProvider.class);
        Iterator<MigrationProvider> providers = loader.iterator();
        while(providers.hasNext())
        {
            MigrationProvider provider = providers.next();
            if (provider.getName().equals(implementation))
            {
                provider.registerJdbiPlugins(jdbi);
                provider.determineCurrentPlaceHolders(jdbi);
                return provider;
            }
        }
        throw new NoMigrationProvider("No migration provider was found for this implementation.");
    }
}