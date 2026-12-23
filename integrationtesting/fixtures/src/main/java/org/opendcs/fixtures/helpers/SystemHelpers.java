package org.opendcs.fixtures.helpers;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.StoreScope;
import org.junit.platform.engine.support.store.Namespace;
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore;
import org.opendcs.fixtures.junit.Namespaces;
import org.opendcs.fixtures.junit.Resources;
import org.opendcs.fixtures.junit.SessionNamespaces;

import uk.org.webcompere.systemstubs.ThrowingRunnable;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.properties.SystemProperties;


public interface SystemHelpers
{
    static void withEnvProps(@NonNull ExtensionContext ctx, @NonNull ThrowingRunnable runnable) throws Exception
    {
        var store = ctx.getStore(StoreScope.LAUNCHER_SESSION, Namespaces.OPENDCS_SETUP);
        var env = store.get(Resources.ENVIRONMENT_STUB, EnvironmentVariables.class);
        var props = store.get(Resources.PROPERTIES_STUB, SystemProperties.class);
        withEnvProps(props, env, runnable);
    }

    static void withEnvProps(@NonNull NamespacedHierarchicalStore<Namespace> store, @NonNull ThrowingRunnable runnable) throws Exception
    {
        var env = store.get(SessionNamespaces.OPENDCS_SETUP, Resources.ENVIRONMENT_STUB, EnvironmentVariables.class);
        var props = store.get(SessionNamespaces.OPENDCS_SETUP, Resources.PROPERTIES_STUB, SystemProperties.class);
        withEnvProps(props, env, runnable);
    }

    static void withEnvProps(SystemProperties props, EnvironmentVariables env, @NonNull ThrowingRunnable runnable) throws Exception
    {
        env.execute(() -> props.execute(runnable));
    }
}
