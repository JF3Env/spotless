/*
 * Copyright 2024-2026 DiffPlug
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.diffplug.spotless.extra.glue.jdt.cleanup;

import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.BUNDLE_FELIX_SCR;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_IMPORT_ORDER;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_ONDEMAND_THRESHOLD;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.INSTANCE_AREA_PREFIX;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.PREF_KEY_IMPORT_ORDER;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.PREF_KEY_ONDEMAND_THRESHOLD;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.PREF_KEY_STATIC_ONDEMAND_THRESHOLD;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.PREF_NODE_JDT_MANIPULATION;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.REQUIRED_BUNDLES;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jdt.core.manipulation.JavaManipulation;
import org.eclipse.jdt.internal.core.manipulation.CodeTemplateContextType;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.osgi.internal.location.EquinoxLocations;
import org.eclipse.text.templates.ContextTypeRegistry;
import org.eclipse.text.templates.TemplatePersistenceData;
import org.eclipse.text.templates.TemplateStoreCore;
import org.osgi.framework.Constants;
import org.osgi.service.prefs.BackingStoreException;

import dev.equo.solstice.NestedJars;
import dev.equo.solstice.ShimIdeBootstrapServices;
import dev.equo.solstice.Solstice;

/**
 * Bootstraps the Equo Solstice OSGi runtime so that {@link Platform} services
 * ({@code IPreferencesService}, {@code JavaModelManager}, ...) are registered before any
 * cleanup runs.
 *
 * <p>This class mirrors the proven pattern from
 * {@code com.diffplug.spotless.extra.glue.groovy.GrEclipseFormatterStepImpl}'s static block.
 * It is a one-shot operation guarded by {@link #bootstrapped}; subsequent calls to
 * {@link #ensureBootstrapped()} are no-ops.
 */
public final class SolsticeBootstrap {

	private static final Logger LOGGER = Logger.getLogger(SolsticeBootstrap.class.getName());
	private static final Object BOOTSTRAP_LOCK = new Object();
	private static boolean bootstrapped;

	private SolsticeBootstrap() {}

	/**
	 * Boots the Solstice OSGi runtime if it has not been booted yet. Safe to call multiple times.
	 *
	 * @throws IllegalStateException if the bootstrap fails on the first invocation
	 */
	public static void ensureBootstrapped() {
		ensureBootstrapped(SolsticeBootstrap::registerInstanceAreaCleanup);
	}

	/** Returns a one-shot bootstrap action wired to {@code instanceAreaRegistrar}. */
	public static Runnable bootstrapper(Consumer<Path> instanceAreaRegistrar) {
		Objects.requireNonNull(instanceAreaRegistrar, "instanceAreaRegistrar");
		return () -> ensureBootstrapped(instanceAreaRegistrar);
	}

	/**
	 * Boots the Solstice OSGi runtime and delegates deletion of the temporary instance area to
	 * {@code instanceAreaRegistrar} (typically owned by the host classloader so no JVM shutdown
	 * hook retains a reference to the isolated P2 classloader).
	 */
	public static void ensureBootstrapped(Consumer<Path> instanceAreaRegistrar) {
		Objects.requireNonNull(instanceAreaRegistrar, "instanceAreaRegistrar");
		synchronized (BOOTSTRAP_LOCK) {
			if (bootstrapped) {
				return;
			}
			Path instanceArea;
			try {
				instanceArea = startSolstice();
			} catch (IOException e) {
				throw new IllegalStateException(
						"Failed to bootstrap Equo Solstice runtime for Eclipse JDT clean up", e);
			}
			try {
				initialiseJavaManipulationPreferenceNodeId();
				seedJdtUiImportPreferences();
				instanceAreaRegistrar.accept(instanceArea);
				bootstrapped = true;
			} catch (RuntimeException | Error e) {
				deleteQuietly(instanceArea);
				throw e;
			}
		}
	}

	private static Path startSolstice() throws IOException {
		Path instanceArea = Files.createTempDirectory(INSTANCE_AREA_PREFIX);
		try {
			NestedJars.setToWarnOnly();
			var nested = NestedJars.onClassPath();
			File nestedDir = nestedJarCacheDirectory(nested, instanceArea);
			nested.confirmAllNestedJarsArePresentOnClasspath(nestedDir);

			Solstice solstice = Solstice.findBundlesOnClasspath();
			solstice.warnAndModifyManifestsToFix();

			Path configurationArea = Files.createDirectory(instanceArea.resolve("configuration"));
			Map<String, String> props = Map.of(
					"osgi.nl", "en_US",
					Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT,
					// Configure Eclipse's default location rather than Solstice's explicit instance-area property.
					// Solstice 1.8.2 URL-encodes the latter into a relative JarUrlResolver directory in the cwd.
					EquinoxLocations.PROP_INSTANCE_AREA_DEFAULT, instanceArea.toUri().toString(),
					EquinoxLocations.PROP_CONFIG_AREA_DEFAULT, configurationArea.toUri().toString());

			// ShimStorage expects a filesystem path, not a file URL. Keep explicit location properties
			// out of ShimIdeBootstrapServices, whose Solstice 1.8.2 resolver encodes them relative to cwd.
			Map<String, String> storageProps = new HashMap<>(props);
			storageProps.put(EquinoxLocations.PROP_CONFIG_AREA, configurationArea.toString());
			solstice.openShim(storageProps);
			ShimIdeBootstrapServices.apply(props, solstice.getContext());
			// Declarative Services so DS-component bundles activate properly.
			solstice.start(BUNDLE_FELIX_SCR);
			// Activating every non-lazy bundle lets the equinox preferences activator register
			// IPreferencesService and the JDT activators register JavaModelManager etc.
			solstice.startAllWithLazy(false);
			// Belt and braces — explicitly request the bundles we depend on in case any was lazy.
			// Drift between this list and EclipseJdtCleanUpStep#REQUIRED_BUNDLES is guarded by
			// EclipseJdtCleanUpStepTest#requiredBundlesAreInSync.
			for (String bundle : REQUIRED_BUNDLES) {
				solstice.start(bundle);
			}
			return instanceArea;
		} catch (IOException | RuntimeException | Error e) {
			deleteQuietly(instanceArea);
			throw e;
		}
	}

	private static File nestedJarCacheDirectory(NestedJars.OnClassPath nested, Path instanceArea) throws IOException {
		// Probe into a private temp subdir instead of CacheLocations.p2nestedJars() so bootstrap
		// never writes to $HOME (which may be read-only or shared across concurrent builds).
		Path probeDir = Files.createDirectory(instanceArea.resolve("nested-jars-probe"));
		File fallback = probeDir.toFile();
		if (!(SolsticeBootstrap.class.getClassLoader() instanceof URLClassLoader loader)) {
			return fallback;
		}
		var classpath = new ArrayList<File>();
		for (var url : loader.getURLs()) {
			if ("file".equals(url.getProtocol())) {
				try {
					classpath.add(Path.of(url.toURI()).toFile());
				} catch (URISyntaxException | IllegalArgumentException exception) {
					throw new IOException("Invalid formatter classpath URL: " + url, exception);
				}
			}
		}
		var required = nested.extractAllNestedJars(fallback).stream().map(entry -> entry.getValue().getName()).toList();
		File resolved = nestedJarCacheDirectory(classpath, required, fallback);
		if (!resolved.equals(fallback)) {
			deleteQuietly(probeDir);
		}
		return resolved;
	}

	static File nestedJarCacheDirectory(Collection<File> classpath, List<String> required, File fallback) {
		if (!required.isEmpty()) {
			// CacheLocations is isolated with the formatter, but Maven/custom providers can use
			// a different cache. Validate the complete directory actually present on this loader.
			for (File jar : classpath) {
				File directory = jar.getParentFile();
				if (directory != null && required.stream().allMatch(name -> classpath.contains(new File(directory, name)))) {
					return directory;
				}
			}
		}
		return fallback;
	}

	/**
	 * Fallback JVM shutdown hook used only when {@link #ensureBootstrapped()} is called directly
	 * without a host-managed cleanup registrar.
	 */
	private static void registerInstanceAreaCleanup(Path instanceArea) {
		Thread hook = new Thread(instanceAreaCleanup(instanceArea), "spotless-jdt-cleanup-tempdir-cleanup");
		hook.setContextClassLoader(null);
		Runtime.getRuntime().addShutdownHook(hook);
	}

	private static void deleteQuietly(Path directory) {
		if (directory != null) {
			instanceAreaCleanup(directory).run();
		}
	}

	static Runnable instanceAreaCleanup(Path instanceArea) {
		// Maven can close the formatter's classloader before JVM shutdown. Bind the delete lambda
		// eagerly while bytecode is still reachable rather than resolving an inner class in the hook.
		Consumer<Path> deleteEntry = path -> {
			try {
				Files.deleteIfExists(path);
			} catch (IOException ignored) {
				// Best-effort: continue cleaning sibling entries if one handle is locked.
			}
		};
		return () -> {
			if (!Files.exists(instanceArea)) {
				return;
			}
			try (Stream<Path> paths = Files.walk(instanceArea)) {
				paths.sorted(Comparator.reverseOrder()).forEach(deleteEntry);
			} catch (IOException ignored) {
				// Shutdown-hook best-effort; nothing actionable on failure.
			}
		};
	}

	/**
	 * The {@code JavaManipulationPlugin#start} activator should have set
	 * {@code JavaManipulation.fgPreferenceNodeId} during {@link Solstice#startAllWithLazy(boolean)},
	 * but if for some reason it did not, force it via reflection (the field is package-private).
	 * Without it, {@code ProjectScope.getNode(null)} throws {@link IllegalArgumentException}.
	 */
	private static void initialiseJavaManipulationPreferenceNodeId() {
		try {
			Class<?> jm = Class.forName("org.eclipse.jdt.core.manipulation.JavaManipulation");
			Field nodeIdField = jm.getDeclaredField("fgPreferenceNodeId");
			nodeIdField.setAccessible(true);
			if (nodeIdField.get(null) == null) {
				nodeIdField.set(null, PREF_NODE_JDT_MANIPULATION);
			}
		} catch (ReflectiveOperationException e) {
			LOGGER.log(Level.WARNING, e,
					() -> "Could not verify JavaManipulation.fgPreferenceNodeId after Solstice bootstrap");
		}
	}

	/**
	 * Cleanups that go through {@code CodeStyleConfiguration.configureImportRewrite()} read JDT-UI
	 * preferences (import order, on-demand threshold, ...). The {@code org.eclipse.jdt.ui} bundle
	 * is intentionally absent from our classpath (we use the headless
	 * {@code org.eclipse.jdt.core.manipulation} only), so the InstanceScope node has no defaults
	 * for those keys. Seed the same defaults Eclipse IDE ships with so the import rewrite path is
	 * non-null.
	 */
	private static void seedJdtUiImportPreferences() {
		try {
			IEclipsePreferences node = InstanceScope.INSTANCE.getNode(PREF_NODE_JDT_MANIPULATION);
			node.put(PREF_KEY_IMPORT_ORDER, DEFAULT_IMPORT_ORDER);
			node.put(PREF_KEY_ONDEMAND_THRESHOLD, DEFAULT_ONDEMAND_THRESHOLD);
			node.put(PREF_KEY_STATIC_ONDEMAND_THRESHOLD, DEFAULT_ONDEMAND_THRESHOLD);
			seedCodeTemplates(node);
			try {
				node.flush();
			} catch (BackingStoreException ignored) {
				// Without an on-disk preferences store the in-memory state is enough; flush is a
				// best-effort.
			}
		} catch (RuntimeException e) {
			LOGGER.log(Level.WARNING, e,
					() -> "Could not seed default JDT-UI import preferences; cleanups using import rewrite may fail");
		}
	}

	private static void seedCodeTemplates(IEclipsePreferences node) {
		if (JavaManipulation.getCodeTemplateContextRegistry() == null) {
			ContextTypeRegistry registry = new ContextTypeRegistry();
			CodeTemplateContextType.registerContextTypes(registry);
			JavaManipulation.setCodeTemplateContextRegistry(registry);
		}
		if (JavaManipulation.getCodeTemplateStore() == null) {
			TemplateStoreCore store = new TemplateStoreCore(
					JavaManipulation.getCodeTemplateContextRegistry(), node, "org.eclipse.jdt.ui.text.custom_code_templates");
			store.add(new TemplatePersistenceData(
					new Template(CodeTemplateContextType.METHODSTUB_ID, "", CodeTemplateContextType.METHODBODY_CONTEXTTYPE, "${body_statement}", false),
					true, CodeTemplateContextType.METHODSTUB_ID));
			store.add(new TemplatePersistenceData(
					new Template(CodeTemplateContextType.CONSTRUCTORSTUB_ID, "", CodeTemplateContextType.CONSTRUCTORBODY_CONTEXTTYPE, "${body_statement}", false),
					true, CodeTemplateContextType.CONSTRUCTORSTUB_ID));
			JavaManipulation.setCodeTemplateStore(store);
		}
	}
}
