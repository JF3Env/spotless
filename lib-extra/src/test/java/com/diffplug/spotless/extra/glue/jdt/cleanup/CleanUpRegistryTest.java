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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Direct unit tests for {@link CleanUpRegistry}. */
class CleanUpRegistryTest {

	@Test
	void reportsUnsupportedEnabledOptionsInStableOrder() {
		Properties profile = new Properties();
		profile.setProperty("cleanup.unknown_z", "true");
		profile.setProperty("cleanup.unknown_a", "true");
		profile.setProperty("cleanup.unknown_disabled", "false");
		profile.setProperty("other.key", "true");
		profile.setProperty("cleanup.format_source_code", "true");
		profile.setProperty("cleanup.make_variable_declarations_final", "true");
		profile.setProperty("cleanup.make_local_variable_final", "true");
		assertThat(CleanUpRegistry.profileProblems(profile, "17")).containsExactly(
				"cleanup.unknown_a: not implemented by the headless cleanup registry",
				"cleanup.unknown_z: not implemented by the headless cleanup registry");
	}

	@Test
	void reportsLanguageRequirementsAndAcceptsTheirBoundaryVersions() {
		Properties profile = new Properties();
		profile.setProperty("cleanup.instanceof", "true");
		profile.setProperty("cleanup.convert_to_switch_expressions", "true");
		assertThat(CleanUpRegistry.profileProblems(profile, "1.8")).containsExactly(
				"cleanup.convert_to_switch_expressions: requires Java 14 or later (configured 1.8)",
				"cleanup.instanceof: requires Java 16 or later (configured 1.8)");
		assertThat(CleanUpRegistry.profileProblems(profile, "14")).containsExactly(
				"cleanup.instanceof: requires Java 16 or later (configured 14)");
		assertThat(CleanUpRegistry.profileProblems(profile, "16")).isEmpty();
	}

	@Test
	void recognizesTheNativeModernizationOptions() {
		Properties profile = new Properties();
		for (String key : List.of("cleanup.use_var", "cleanup.stringconcat_to_textblock",
				"cleanup.stringconcat_stringbuffer_stringbuilder", "cleanup.multi_catch",
				"cleanup.insert_inferred_type_arguments", "cleanup.remove_redundant_type_arguments",
				"cleanup.try_with_resource", "cleanup.organize_imports", "cleanup.sort_members",
				"cleanup.sort_members_all", "cleanup.use_blocks", "cleanup.always_use_blocks")) {
			profile.setProperty(key, "true");
		}
		assertThat(CleanUpRegistry.profileProblems(profile, "15")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({
			"cleanup.use_var,10",
			"cleanup.use_string_is_blank,11",
			"cleanup.convert_to_switch_expressions,14",
			"cleanup.stringconcat_to_textblock,15",
			"cleanup.stringconcat_stringbuffer_stringbuilder,15",
			"cleanup.instanceof,16",
			"cleanup.switch_for_instanceof_pattern,21",
			"cleanup.module_imports,25"
	})
	void modernizationLanguageBoundaries(String key, int minimum) {
		Properties profile = new Properties();
		profile.setProperty(key, "true");
		assertThat(CleanUpRegistry.profileProblems(profile, Integer.toString(minimum - 1)))
				.containsExactly(key + ": requires Java " + minimum + " or later (configured " + (minimum - 1) + ")");
		assertThat(CleanUpRegistry.profileProblems(profile, Integer.toString(minimum))).isEmpty();
	}

	@Test
	void recognizesNativeSimplificationsAtTheMinimumSupportedJavaLevel() {
		Properties profile = new Properties();
		for (String key : List.of("cleanup.primitive_rather_than_wrapper", "cleanup.stringbuffer_to_stringbuilder",
				"cleanup.stringbuilder_for_local_vars", "cleanup.stringbuilder", "cleanup.remove_redundant_modifiers",
				"cleanup.remove_redundant_semicolons", "cleanup.no_super", "cleanup.add_all",
				"cleanup.collection_cloning", "cleanup.remove_unnecessary_array_creation",
				"cleanup.add_missing_annotations", "cleanup.add_missing_override_annotations",
				"cleanup.add_missing_deprecated_annotations", "cleanup.static_inner_class",
				"cleanup.objects_equals", "cleanup.hash", "cleanup.join", "cleanup.single_used_field")) {
			profile.setProperty(key, "true");
		}
		assertThat(CleanUpRegistry.profileProblems(profile, "8")).isEmpty();
	}

	@Test
	void accountsForEveryEclipseCleanUpConstant() throws Exception {
		Properties allEnabled = new Properties();
		for (java.lang.reflect.Field field : org.eclipse.jdt.internal.corext.fix.CleanUpConstants.class.getFields()) {
			if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
				String value = (String) field.get(null);
				if (value != null && value.startsWith("cleanup.")) {
					allEnabled.setProperty(value, "true");
				}
			}
		}
		allEnabled.setProperty(org.eclipse.jdt.internal.ui.fix.UnimplementedCodeCleanUpCore.MAKE_TYPE_ABSTRACT, "true");
		assertThat(allEnabled.size()).isGreaterThanOrEqualTo(158);
		assertThat(CleanUpRegistry.profileProblems(allEnabled, "25")).isEmpty();
	}

	@Test
	void buildAllReturnsAllRegisteredCleanupsInOrder() {
		List<ICleanUp> cleanUps = CleanUpRegistry.buildAll();
		assertThat(cleanUps).hasSize(100);
		List<String> names = cleanUps.stream().map(c -> c.getClass().getSimpleName()).toList();
		assertThat(names).containsSubsequence(
				"UnusedCodeCleanUpCore",
				"ControlStatementsCleanUp",
				"Java50CleanUpCore",
				"LambdaExpressionsCleanUpCore",
				"SwitchExpressionsCleanUpCore",
				"TryWithResourceCleanUp",
				"SystemPropertyConstantsCleanUp",
				"AddAllCleanUpCore",
				"StringConcatToTextBlockCleanUpCore",
				"VarCleanUpCore",
				"ModuleImportsCleanUpCore",
				"OrganizeImportsCleanUp",
				"SortMembersCleanUp");
	}

	@Test
	void buildAllReturnsFreshInstancesEachCall() {
		List<ICleanUp> first = CleanUpRegistry.buildAll();
		List<ICleanUp> second = CleanUpRegistry.buildAll();
		assertThat(first).hasSameSizeAs(second);
		for (int i = 0; i < first.size(); i++) {
			assertThat(first.get(i)).isNotSameAs(second.get(i));
			assertThat(first.get(i).getClass()).isEqualTo(second.get(i).getClass());
		}
	}

	@Test
	void buildForSelectsOnlyActiveCleanUpsInRegistrationOrder() {
		Properties profile = new Properties();
		profile.setProperty("cleanup.use_blocks", "false");
		profile.setProperty("cleanup.always_use_blocks", "true");
		profile.setProperty("cleanup.add_all", "true");
		profile.setProperty("cleanup.collection_cloning", "true");
		profile.setProperty("cleanup.sort_members", "true");
		assertThat(CleanUpRegistry.buildFor(profile).stream().map(c -> c.getClass().getSimpleName()).toList())
				.containsExactly("AddAllCleanUpCore", "AstRewriteCleanUp", "SortMembersCleanUp");
		assertThat(CleanUpRegistry.buildFor(new Properties())).isEmpty();
	}

	@Test
	void supportedOptionsExposesRegisteredKeys() {
		assertThat(CleanUpRegistry.supportedOptions())
				.contains("cleanup.remove_unused_imports", "cleanup.use_blocks", "cleanup.try_with_resource",
						"cleanup.organize_imports", "cleanup.sort_members", "cleanup.add_missing_override_annotations")
				.doesNotContain("cleanup.format_source_code", "cleanup.showwizard");
	}

	@Test
	void addOptionalSkipsMissingClassesAndWrapsInstantiationFailures() {
		List<CleanUpRegistry.Entry> entries = new ArrayList<>();
		CleanUpRegistry.addOptional(entries, "com.diffplug.spotless.NoSuchCleanUp", "cleanup.missing");
		assertThat(entries).isEmpty();

		CleanUpRegistry.addOptional(entries, AbstractBrokenCleanUp.class.getName(), "cleanup.broken");
		assertThat(entries).hasSize(1);
		assertThatThrownBy(() -> entries.get(0).factory().get())
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining(AbstractBrokenCleanUp.class.getName());
	}

	@Test
	void ignoresDisabledMasterSubordinatesAndFormattingMetadataFromEclipseExports() {
		Properties exported = new Properties();
		// Real Eclipse exports leave radio-button subordinates "true" even when master is "false".
		exported.setProperty("cleanup.format_source_code", "false");
		exported.setProperty("cleanup.format_source_code_changes_only", "true");
		exported.setProperty("cleanup.showwizard", "true");
		exported.setProperty("cleanup.use_blocks", "false");
		exported.setProperty("cleanup.always_use_blocks", "true");
		exported.setProperty("cleanup.add_missing_annotations", "false");
		exported.setProperty("cleanup.add_missing_override_annotations", "true");
		exported.setProperty("cleanup.add_missing_override_annotations_interface_methods", "true");
		exported.setProperty("cleanup.make_variable_declarations_final", "true");
		exported.setProperty("cleanup.make_local_variable_final", "true");
		assertThat(CleanUpRegistry.profileProblems(exported, "17")).isEmpty();
		assertThat(CleanUpRegistry.isEffectivelyEnabled(exported, "cleanup.always_use_blocks")).isFalse();
		assertThat(CleanUpRegistry.isEffectivelyEnabled(exported, "cleanup.add_missing_override_annotations_interface_methods")).isFalse();
		assertThat(CleanUpRegistry.isEffectivelyEnabled(exported, "cleanup.format_source_code_changes_only")).isFalse();
		assertThat(CleanUpRegistry.isEffectivelyEnabled(exported, "cleanup.make_local_variable_final")).isTrue();

		exported.setProperty("cleanup.use_blocks", "true");
		assertThat(CleanUpRegistry.isEffectivelyEnabled(exported, "cleanup.always_use_blocks")).isTrue();
	}

	@Test
	void privateConstructorIsInvocableViaReflection() throws Exception {
		Constructor<CleanUpRegistry> ctor = CleanUpRegistry.class.getDeclaredConstructor();
		assertThat(Modifier.isPrivate(ctor.getModifiers())).isTrue();
		ctor.setAccessible(true);
		assertThat(ctor.newInstance()).isNotNull();
	}

	abstract static class AbstractBrokenCleanUp implements ICleanUp {
		AbstractBrokenCleanUp() {}
	}
}
