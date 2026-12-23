package org.opendcs.fixtures.junit;

import org.junit.platform.engine.support.store.Namespace;

public interface SessionNamespaces
{
    static Namespace OPENDCS_SETUP = Namespace.create("BaseConfiguration");
    static Namespace API_SETUP = Namespace.create("ApiSetup");
}
