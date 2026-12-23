package org.opendcs.fixtures.junit;

import org.jspecify.annotations.NonNull;
import org.junit.platform.engine.support.store.Namespace;

public interface SessionNamespaces
{
    static @NonNull Namespace OPENDCS_SETUP = Namespace.create("OpenDcsSetup");
    static @NonNull Namespace API_SETUP = Namespace.create("ApiSetup");
}
