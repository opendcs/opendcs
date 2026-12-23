package org.opendcs.fixtures.junit;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;

/**
 * Why JUNIT uses two difference "Namespace" classes to ultimately refere to the same thing.
 * I have no idea. But perhaps later we can find a way around that.
 * Namespaces
 */
public interface Namespaces
{
    static @NonNull Namespace OPENDCS_SETUP = Namespace.create("OpenDcsSetup");
    static @NonNull Namespace API_SETUP = Namespace.create("ApiSetup");
}
