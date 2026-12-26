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

import java.util.List;
import java.util.Map;

import org.eclipse.jdt.core.JavaCore;

/**
 * Centralised constants used across the headless Eclipse JDT clean-up implementation.
 *
 * <p>Used by {@link com.diffplug.spotless.extra.glue.jdt.EclipseJdtCleanUpImpl}
 * and its companion source-model classes inside the isolated JDT classloader.
 */
public final class CleanUpConstants {

	private CleanUpConstants() {}

	/** Default Java source/target/compliance level when javaVersion is omitted. */
	public static final String JAVA_LEVEL = "17";

	/** Compiler options seeded for every cleanup AST. Immutable. */
	public static final Map<String, String> DEFAULT_COMPILER_OPTIONS = optionsFor(JAVA_LEVEL);

	/** Validate against the selected JDT's capabilities rather than the host JVM's version. */
	public static Map<String, String> compilerOptions(String version) {
		String jdtVersion = "8".equals(version) ? "1.8" : version;
		if (!JavaCore.isJavaSourceVersionSupportedByCompiler(jdtVersion)) {
			throw new IllegalArgumentException("Java source version " + version
					+ " is not supported by the selected Eclipse JDT; supported versions: "
					+ JavaCore.getAllJavaSourceVersionsSupportedByCompiler());
		}
		return optionsFor(jdtVersion);
	}

	private static Map<String, String> optionsFor(String jdtVersion) {
		return Map.of(
				JavaCore.COMPILER_SOURCE, jdtVersion,
				JavaCore.COMPILER_COMPLIANCE, jdtVersion,
				JavaCore.COMPILER_CODEGEN_TARGET_PLATFORM, jdtVersion,
				JavaCore.COMPILER_DOC_COMMENT_SUPPORT, JavaCore.ENABLED);
	}

	/** File name advertised on the synthetic compilation unit when the source has no public type. */
	public static final String DEFAULT_UNIT_NAME = "CleanUpUnit.java";

	/** Project name on the synthetic IProject stub. */
	public static final String STUB_PROJECT_NAME = "SpotlessCleanUpProject";

	/** Temp dir prefix used when the Solstice runtime needs an instance area on disk. */
	public static final String INSTANCE_AREA_PREFIX = "spotless-jdt-cleanup";

	// Duplicated in EclipseJdtCleanUpStep#REQUIRED_BUNDLES across isolated classloaders;
	// EclipseJdtCleanUpStepTest#requiredBundlesAreInSync prevents drift.
	public static final String BUNDLE_FELIX_SCR = "org.apache.felix.scr";
	public static final String BUNDLE_EQUINOX_PREFERENCES = "org.eclipse.equinox.preferences";
	public static final String BUNDLE_CORE_RUNTIME = "org.eclipse.core.runtime";
	public static final String BUNDLE_JDT_CORE = "org.eclipse.jdt.core";
	public static final String BUNDLE_JDT_CORE_MANIPULATION = "org.eclipse.jdt.core.manipulation";
	public static final String BUNDLE_LTK_CORE_REFACTORING = "org.eclipse.ltk.core.refactoring";

	/** The complete set of bundles started during {@code SolsticeBootstrap.startSolstice}. */
	public static final List<String> REQUIRED_BUNDLES = List.of(
			BUNDLE_JDT_CORE,
			BUNDLE_JDT_CORE_MANIPULATION,
			BUNDLE_LTK_CORE_REFACTORING,
			BUNDLE_CORE_RUNTIME,
			BUNDLE_EQUINOX_PREFERENCES);

	// Seeded into InstanceScope because org.eclipse.jdt.ui is intentionally absent.
	public static final String PREF_NODE_JDT_MANIPULATION = "org.eclipse.jdt.core.manipulation";
	public static final String PREF_KEY_IMPORT_ORDER = "org.eclipse.jdt.ui.importorder";
	public static final String PREF_KEY_ONDEMAND_THRESHOLD = "org.eclipse.jdt.ui.ondemandthreshold";
	public static final String PREF_KEY_STATIC_ONDEMAND_THRESHOLD = "org.eclipse.jdt.ui.staticondemandthreshold";
	public static final String DEFAULT_IMPORT_ORDER = "java;javax;org;com";
	public static final String DEFAULT_ONDEMAND_THRESHOLD = "99";

	/** Profile key forced to {@code false} because Spotless manages formatting separately. */
	public static final String FORMAT_SOURCE_CODE_KEY = "cleanup.format_source_code";
}
