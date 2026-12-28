package org.opendcs.spi.database;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.sql.SQLException;

import org.opendcs.database.api.DataTransaction;
import org.opendcs.database.api.OpenDcsDataException;

/** Work to run after schema migrations on an existing database. */
public interface AfterUpdate
{
    /** A stable name for logging and future command line selection. */
    String name();

    /** Use only this transaction for database work; the caller commits or rolls it back. */
    void run(DataTransaction transaction) throws SQLException, OpenDcsDataException;

    /**
     * Used in cases where we realized after the fact that things aren't requite right.
     * Will alter to or expanded later to allow runtime/user controller of gating the given action.
     * Disabled
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    public @interface Disabled
    {
        String reason() default "";
    }
}
