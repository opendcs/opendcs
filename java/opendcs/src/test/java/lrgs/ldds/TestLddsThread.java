package lrgs.ldds;

import java.io.IOException;
import java.net.Socket;

import lrgs.common.DcpMsgRetriever;
import lrgs.common.DcpMsgSource;
import lrgs.common.DcpNameMapper;

/** A client connection that is never started and has no archive behind it. */
class TestLddsThread extends LddsThread
{
    TestLddsThread(Socket socket) throws IOException
    {
        super(null, socket, 1, null);
        statLogger = new StatLogger()
        {
            @Override
            public void logStat(LddsThread lt) { }

            @Override
            public void incrNumAuth() { }

            @Override
            public void incrNumUnAuth() { }

            @Override
            public void incrBadPasswords() { }

            @Override
            public void incrBadUsernames() { }
        };
    }

    @Override
    protected DcpMsgSource makeDcpMsgSource() { return null; }

    @Override
    protected DcpMsgRetriever makeDcpMsgRetriever() { return null; }

    @Override
    protected DcpNameMapper makeDcpNameMapper() { return null; }

    @Override
    public boolean isAuthRequired() { return false; }

    @Override
    public boolean isSameUserMultAttachOK() { return true; }
}
