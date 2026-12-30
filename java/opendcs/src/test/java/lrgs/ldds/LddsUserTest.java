package lrgs.ldds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LddsUserTest
{
    private static final String LONGEST = String.join("", Collections.nCopies(64, "a"));

    @TempDir
    Path lrgsHome;

    @Test
    void valid_names()
    {
        for (String name : new String[] {"river.office", "dcs-user_1", "user@example.com", LONGEST})
        {
            assertTrue(LddsUser.isValidName(name), name);
        }

        for (String name : new String[] {null, "", "..", "../other", "..\\other", ".hidden", "$HOME",
                                         "alice:dds", "alice\nbob", LONGEST + "a"})
        {
            assertFalse(LddsUser.isValidName(name), name);
        }
    }

    @Test
    void user_directory() throws Exception
    {
        String userRoot = Files.createDirectory(lrgsHome.resolve("users")).toString();
        Files.createDirectory(lrgsHome.resolve("other"));

        assertThrows(UnknownUserException.class, () -> new LddsUser("../other", userRoot));

        // The reply must not contain the server path.
        UnknownUserException ex = assertThrows(UnknownUserException.class, () -> new LddsUser("nobody", userRoot));
        assertEquals("No such LRGS User 'nobody'", ex.getMessage());
    }
}
