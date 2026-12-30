package org.opendcs.lrgs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.opendcs.fixtures.lrgs.LrgsTestInstance;

import ilex.util.PasswordFile;
import ilex.util.PasswordFileEntry;
import lrgs.apiadmin.AuthenticatorString;
import lrgs.common.LrgsErrorCode;
import lrgs.ldds.LddsClient;
import lrgs.ldds.ServerError;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

/** Logins to a running LRGS. */
@ExtendWith(SystemStubsExtension.class)
class DdsLoginTest
{
    private static LrgsTestInstance lrgs;
    private static File lrgsHome;

    @BeforeAll
    static void setup() throws Exception
    {
        lrgsHome = Files.createTempDirectory("lrgshome").toFile();
        System.setProperty("DCSTOOL_USERDIR", lrgsHome.getAbsolutePath());
        new File(lrgsHome, "users/alice").mkdirs();
        new File(lrgsHome, "users/lrgsadmin").mkdirs();
        new File(lrgsHome, "other").mkdirs();
        lrgs = new LrgsTestInstance(lrgsHome);
        lrgs.getConfig().setMiscProp("ddsFailedLoginDelay", "0");
    }

    @Test
    void login_without_password() throws Exception
    {
        // Refused by default.
        assertRefused(LrgsErrorCode.DDDSAUTHFAILED, () -> login("alice"));

        lrgs.getConfig().ddsRequireAuth = false;
        try
        {
            login("alice");
            assertRefused(LrgsErrorCode.DINVALIDUSER, () -> login("../other"));
        }
        finally
        {
            lrgs.getConfig().ddsRequireAuth = true;
        }
    }

    @Test
    void login_with_no_password_assigned() throws Exception
    {
        PasswordFileEntry alice = new PasswordFileEntry("alice", "secret");
        alice.assignRole("dds");
        PasswordFile passwords = new PasswordFile(new File(lrgsHome, ".lrgs.passwd"));
        passwords.addEntry(alice);
        passwords.write();
        login(alice);

        // All zeros is stored when no password is assigned.
        alice.setShaPassword(new byte[20]);
        passwords.write();
        assertRefused(LrgsErrorCode.DDDSAUTHFAILED, () -> login(alice));
    }

    @Test
    void login_with_default_password() throws Exception
    {
        PasswordFileEntry admin = new PasswordFileEntry("lrgsadmin", "lrgsadmin");
        admin.assignRole("dds");
        PasswordFile passwords = new PasswordFile(new File(lrgsHome, ".lrgs.passwd"));
        passwords.addEntry(admin);
        passwords.write();
        assertRefused(LrgsErrorCode.DDDSAUTHFAILED, () -> login(admin));

        admin.setPassword("changed");
        passwords.write();
        login(admin);
    }

    @Test
    void delay_after_failed_logins() throws Exception
    {
        PasswordFileEntry alice = new PasswordFileEntry("alice", "secret");
        alice.assignRole("dds");
        PasswordFile passwords = new PasswordFile(new File(lrgsHome, ".lrgs.passwd"));
        passwords.addEntry(alice);
        passwords.write();

        lrgs.getConfig().setMiscProp("ddsFailedLoginDelay", "1");
        try
        {
            for (int i = 0; i < 6; i++)
            {
                assertRefused(LrgsErrorCode.DDDSAUTHFAILED, () -> login(new PasswordFileEntry("alice", "wrong")));
            }

            // The right password still works, after a wait.
            long start = System.nanoTime();
            login(alice);
            assertTrue(System.nanoTime() - start > 500_000_000L);
        }
        finally
        {
            lrgs.getConfig().setMiscProp("ddsFailedLoginDelay", "0");
        }
    }

    @Test
    void connections_per_address() throws Exception
    {
        LddsClient first = new LddsClient("localhost", lrgs.getDdsPort());
        first.connect();
        lrgs.getConfig().ddsRequireAuth = false;
        try
        {
            first.sendHello("alice");
            lrgs.getConfig().setMiscProp("ddsMaxClientsPerAddress", "1");
            assertThrows(IOException.class, () -> login("alice"));

            lrgs.getConfig().setMiscProp("ddsMaxClientsPerAddress", "0");
            login("alice");
        }
        finally
        {
            lrgs.getConfig().ddsRequireAuth = true;
            lrgs.getConfig().otherProps.remove("ddsMaxClientsPerAddress");
            first.disconnect();
        }
    }

    private static void assertRefused(int errorCode, Executable login)
    {
        ServerError ex = assertThrows(ServerError.class, login);
        assertEquals(errorCode, ex.Derrno, ex.toString());
    }

    private static void login(PasswordFileEntry user) throws Exception
    {
        LddsClient client = new LddsClient("localhost", lrgs.getDdsPort());
        client.connect();
        try
        {
            client.sendAuthHello(user, AuthenticatorString.ALGO_SHA256);
        }
        finally
        {
            client.disconnect();
        }
    }

    private static void login(String userName) throws Exception
    {
        LddsClient client = new LddsClient("localhost", lrgs.getDdsPort());
        client.connect();
        try
        {
            client.sendHello(userName);
        }
        finally
        {
            client.disconnect();
        }
    }
}
