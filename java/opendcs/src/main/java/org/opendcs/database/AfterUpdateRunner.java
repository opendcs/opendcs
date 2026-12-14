package org.opendcs.database;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.opendcs.database.api.DataTransaction;
import org.opendcs.database.api.OpenDcsDataException;
import org.opendcs.database.api.OpenDcsDataRuntimeException;
import org.opendcs.database.api.OpenDcsDatabase;
import org.opendcs.spi.database.AfterUpdate;
import org.opendcs.spi.database.AfterUpdate.Disabled;
import org.opendcs.util.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.openide.util.Lookup;

/** Discovers and executes after-updaters, each in its own database transaction. */
public final class AfterUpdateRunner
{
    private static final Logger log = LoggerFactory.getLogger(AfterUpdateRunner.class);

    private AfterUpdateRunner()
    {
    }

    public static void run(OpenDcsDatabase database) throws OpenDcsDataException
    {
        run(database, Lookup.getDefault()
                            .lookupAll(AfterUpdate.class)
                            .stream());
    }

    /** Package visible for testing transaction isolation. */
    static void run(OpenDcsDatabase database, List<AfterUpdate> updaters) throws OpenDcsDataException
    {
        run(database, updaters.stream());
    }

    /** Package visible for testing transaction isolation. */
    static void run(OpenDcsDatabase database, Stream<? extends AfterUpdate> updaters) throws OpenDcsDataException
    {
        try
        {
            final Set<String> names = new HashSet<>();
            updaters.filter(Objects::nonNull)
                    .filter(updater ->!updater.getClass().isAnnotationPresent(Disabled.class))
                    .peek(updater ->
                    {
                        if (!names.add(updater.name()))
                        {
                            throw new IllegalArgumentException("Duplicate after-updater name: " + updater.name());
                        }
                    })
                    .peek(updater -> log.info("Running after-update task '{}'", updater.name()))
                    .map(updater -> run(updater, database))
                    .filter(Result::isFailure)
                    .map(result -> result.failure())
                    .forEach(ex ->
                    {
                        throw new OpenDcsDataRuntimeException(ex);
                    });
        }
        catch (OpenDcsDataRuntimeException ex)
        {
            if (ex.getCause() instanceof OpenDcsDataException odcsEx)
            {
                throw odcsEx;
            }
            throw ex;
        }
    }

    private static final @NonNull Result<Integer, OpenDcsDataException> run(AfterUpdate updater, OpenDcsDatabase database)
    {
        try (DataTransaction transaction = database.newTransaction())
        {
            transaction.wrapErrors(() -> updater.run(transaction));
            return Result.success(1);
        }
        catch (OpenDcsDataException ex)
        {
            return Result.failure(ex);
        }
    }
}
