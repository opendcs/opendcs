package org.opendcs.utils.sql;

import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Objects;

/** Frees registered SQL arrays in reverse order when closed. */
public final class SqlArrayResources implements AutoCloseable
{
    private final ArrayList<Array> arrays = new ArrayList<>();

    public Array add(Array array)
    {
        arrays.add(Objects.requireNonNull(array));
        return array;
    }

    @Override
    public void close() throws SQLException
    {
        SQLException failure = null;
        while (!arrays.isEmpty())
        {
            try
            {
                arrays.remove(arrays.size()-1).free();
            }
            catch (SQLException ex)
            {
                if (failure == null)
                {
                    failure = ex;
                }
                else if (failure != ex)
                {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (failure != null)
        {
            throw failure;
        }
    }
}
