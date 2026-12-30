package org.opendcs.utils.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SqlArrayResourcesTest
{
    @Test
    void freesRegisteredArrays() throws SQLException
    {
        TestArray first = new TestArray();
        TestArray second = new TestArray();

        try (SqlArrayResources arrays = new SqlArrayResources())
        {
            assertSame(first, arrays.add(first));
            arrays.add(second);

            assertEquals(0, first.freeCount);
            assertEquals(0, second.freeCount);
        }

        assertEquals(1, first.freeCount);
        assertEquals(1, second.freeCount);
    }

    private static final class TestArray implements Array
    {
        private int freeCount;

        @Override
        public void free()
        {
            freeCount++;
        }

        @Override
        public String getBaseTypeName()
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getBaseType()
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object getArray()
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object getArray(Map<String, Class<?>> map)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object getArray(long index, int count)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object getArray(long index, int count, Map<String, Class<?>> map)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public ResultSet getResultSet()
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public ResultSet getResultSet(Map<String, Class<?>> map)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public ResultSet getResultSet(long index, int count)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public ResultSet getResultSet(long index, int count, Map<String, Class<?>> map)
        {
            throw new UnsupportedOperationException();
        }
    }
}