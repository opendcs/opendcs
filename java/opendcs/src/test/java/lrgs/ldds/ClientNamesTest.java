package lrgs.ldds;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ilex.util.PropertiesUtil;
import lrgs.common.ArchiveException;
import lrgs.common.DcpMsgRetriever;
import lrgs.common.LrgsErrorCode;

/** Names and properties from a client must not reach other files or user records. */
class ClientNamesTest
{
    private static final byte[] LIST = bytes("4561A4AE:TESTSITE1 Test site\n");

    /** A path with a terminal escape, which must not be in replies. */
    private static final String BAD_NAME = "../\u001b[2J";

    @TempDir
    Path lrgsHome;

    private Path sandbox;
    private Path netlistDir;
    private String savedLrgsHome;
    private ServerSocket listener;
    private Socket client;
    private Socket server;
    private TestLddsThread ldds;

    @BeforeEach
    void setup() throws Exception
    {
        savedLrgsHome = System.getProperty("LRGSHOME");
        System.setProperty("LRGSHOME", lrgsHome.toString());
        netlistDir = Files.createDirectory(lrgsHome.resolve("netlist"));
        sandbox = Files.createDirectories(lrgsHome.resolve("users/alice"));

        listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        client = new Socket(listener.getInetAddress(), listener.getLocalPort());
        client.setSoTimeout(5000);
        server = listener.accept();
        ldds = new TestLddsThread(server);
        ldds.user = new LddsUser("alice", sandbox.getParent().toString());
        ldds.user.isAuthenticated = true;
        ldds.user.isAdmin = true;
    }

    @AfterEach
    void teardown() throws IOException
    {
        if (savedLrgsHome == null)
        {
            System.clearProperty("LRGSHOME");
        }
        else
        {
            System.setProperty("LRGSHOME", savedLrgsHome);
        }
        client.close();
        server.close();
        listener.close();
    }

    @Test
    void login_name()
    {
        for (LddsCommand cmd : new LddsCommand[] {
            new CmdHello(bytes(BAD_NAME + " 14")),
            new CmdAuthHello(bytes(BAD_NAME + " 26357120000 00 14"))})
        {
            UnknownUserException ex = assertThrows(UnknownUserException.class, () -> cmd.execute(ldds));
            assertEquals("Invalid LRGS User name '../?[2J'", ex.getMessage());
        }
    }

    @Test
    void user_command_name()
    {
        for (String subcmd : new String[] {"rm", "set", "pw"})
        {
            assertRefused(LrgsErrorCode.DINVALIDUSER, new CmdUser(bytes(subcmd + " " + BAD_NAME + " - -")));
        }
    }

    @Test
    void user_properties() throws Exception
    {
        String hash = String.join("", Collections.nCopies(40, "0"));
        Path passwords = Files.write(lrgsHome.resolve(".lrgs.passwd"), bytes("alice:dds:" + hash + ":maxdcps=5\n"));
        ldds.user.isAdmin = false;

        // Only an administrator can change maxdcps.
        new CmdUser(bytes("set alice - - office=river,maxdcps=9,MAXDCPS=9")).execute(ldds);
        assertEquals(PropertiesUtil.string2props("office=river,maxdcps=5"),
            CmdAuthHello.getPasswordFileEntry("alice").getProperties());

        // An extra record, and a property hidden in the name of another.
        byte[] saved = Files.readAllBytes(passwords);
        for (String props : new String[] {"a=b\nalice:dds,admin:" + hash + ":", ";:x,maxdcps=9,y:z"})
        {
            assertRefused(LrgsErrorCode.DBADKEYWORD, new CmdUser(bytes("set alice - - " + props)));
        }
        assertArrayEquals(saved, Files.readAllBytes(passwords));
    }

    @Test
    void search_criteria_list() throws Exception
    {
        ldds.msgretriever = new DcpMsgRetriever();
        ldds.msgretriever.setUserSandbox(sandbox.toFile());
        Files.write(sandbox.resolve("my.nl"), LIST);
        Files.write(sandbox.resolve(".suspended"), LIST);
        Files.write(netlistDir.resolve("${java.user.name}"), LIST);
        Files.write(lrgsHome.resolve("outside"), LIST);

        for (String name : new String[] {"my", "/lists/my.nl", "C:\\lists\\my.nl", "${java.user.name}"})
        {
            searchCriteria(name).execute(ldds);
            assertEquals(1, ldds.msgretriever.getAggregateListLength(), name);
        }

        // Two names for the same list, which is only loaded once.
        searchCriteria("my\nNETWORK_LIST: lists/my.nl").execute(ldds);
        assertEquals(1, ldds.msgretriever.getAggregateListLength());

        for (String name : new String[] {"${java.LRGSHOME}/outside", ".suspended"})
        {
            assertRefused(LrgsErrorCode.DNOSUCHFILE, searchCriteria(name));
        }
    }

    @Test
    void user_list() throws Exception
    {
        LddsInputStream replies = new LddsInputStream(client.getInputStream());

        new CmdRecvNetList("../my.nl", LIST).execute(ldds);
        replies.getMessage();
        new CmdSendNetList("lists/..\\my.nl").execute(ldds);
        assertContents(LIST, replies.getMessage());

        assertRefused(LrgsErrorCode.DBADNLIST, new CmdRecvNetList(".suspended", LIST));
    }

    @Test
    void user_list_limit() throws Exception
    {
        for (int i = 0; i < CmdRecvNetList.MAX_USER_FILES; i++)
        {
            Files.createFile(sandbox.resolve(i + ".nl"));
        }

        assertRefused(LrgsErrorCode.DNLISTXCD, new CmdRecvNetList("new.nl", LIST));
        new CmdRecvNetList("0.nl", LIST).execute(ldds);
        assertArrayEquals(LIST, Files.readAllBytes(sandbox.resolve("0.nl")));
    }

    @Test
    void shared_list() throws Exception
    {
        Path list = netlistDir.resolve("my.nl");
        LddsInputStream replies = new LddsInputStream(client.getInputStream());

        new CmdInstallConfig(config("netlist:my.nl", LIST)).execute(ldds);
        replies.getMessage();
        assertRefused(LrgsErrorCode.DBADINPUTFILE, new CmdInstallConfig(config("netlist:my.nl")));
        new CmdReturnConfig(config("netlist:my.nl")).execute(ldds);
        assertContents(LIST, replies.getMessage());
        new CmdInstallConfig(config("netlist-delete:my.nl")).execute(ldds);
        assertFalse(Files.exists(list));

        assertRefused(LrgsErrorCode.DBADNLIST, new CmdReturnConfig(config("netlist:../outside")));
        assertRefused(LrgsErrorCode.DBADNLIST, new CmdInstallConfig(config("netlist:../outside", LIST)));
        assertRefused(LrgsErrorCode.DBADNLIST, new CmdInstallConfig(config("netlist-delete:../outside")));
    }

    /** A name that was cut to fit its field could delete a different list. */
    @Test
    void shared_list_long_name() throws Exception
    {
        String name = String.join("", Collections.nCopies(CmdInstallConfig.MAX_NEW_LIST_NAME + 1, "a"));
        assertRefused(LrgsErrorCode.DBADNLIST, new CmdInstallConfig(config("netlist:" + name, LIST)));

        // Lists that already have a long name can be updated.
        Files.createFile(netlistDir.resolve(name));
        new CmdInstallConfig(config("netlist:" + name, LIST)).execute(ldds);
        assertRefused(LrgsErrorCode.DBADNLIST, new CmdInstallConfig(config("netlist-delete:" + name)));
    }

    private void assertRefused(int errorCode, LddsCommand cmd)
    {
        ArchiveException ex = assertThrows(ArchiveException.class, () -> cmd.execute(ldds));
        assertEquals(errorCode, ex.getErrorCode(), ex.getMessage());
        assertFalse(ex.getMessage().contains("\u001b"));
    }

    /** The contents follow a 64 byte name field. */
    private static void assertContents(byte[] expected, LddsMessage reply)
    {
        assertArrayEquals(expected, Arrays.copyOfRange(reply.MsgData, 64, reply.MsgData.length));
    }

    private static LddsCommand searchCriteria(String list)
    {
        return new CmdRecvSearchCrit(bytes("NETWORK_LIST: " + list + "\n"));
    }

    private static byte[] config(String name, byte... contents)
    {
        byte[] ret = Arrays.copyOf(bytes(name), 64 + contents.length);
        System.arraycopy(contents, 0, ret, 64, contents.length);
        return ret;
    }

    private static byte[] bytes(String text)
    {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
