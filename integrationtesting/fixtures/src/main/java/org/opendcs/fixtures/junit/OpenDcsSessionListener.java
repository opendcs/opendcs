package org.opendcs.fixtures.junit;

import org.jspecify.annotations.NonNull;
import org.junit.platform.commons.PreconditionViolationException;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import org.opendcs.fixtures.extensions.opendcs.StartApiListener;
import org.opendcs.fixtures.extensions.opendcs.StartConfigurationListener;
import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.openide.util.lookup.ServiceProvider;
import org.slf4j.Logger;

@ServiceProvider(service = LauncherSessionListener.class)
public class OpenDcsSessionListener implements LauncherSessionListener
{
    private static final Logger log = OpenDcsLoggerFactory.getLogger();
    @Override
    public void launcherSessionOpened(@NonNull LauncherSession session)
    {
        log.warn("CREATING CONFIGURATION");
        String engine = System.getProperty("opendcs.test.engine");
        if (engine == null)
        {
            throw new PreconditionViolationException("You must set the provide 'opendcs.test.engine' in a system property to run the tests against");
        }
        session.getLauncher()
               .registerTestExecutionListeners(new StartConfigurationListener(engine, session.getStore()),
                                               new StartApiListener(session.getStore()))
               ;

    };

}
