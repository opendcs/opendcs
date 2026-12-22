package org.opendcs.fixtures.junit;

import org.junit.jupiter.api.extension.ExtensionContext.Namespace;

/**
 * Why JUNIT uses two difference "Namespace" classes to ultimately refere to the same thing.
 * I have no idea. But perhaps later we can find a way around that.
 * Namespaces
 */
public interface Namespaces
{
    static Namespace OPENDCS_SETUP = Namespace.create("TEST");
}
