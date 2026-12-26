/*
 * Copyright 2026 DiffPlug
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

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.Map;

import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.internal.corext.fix.CleanUpConstants;
import org.eclipse.jdt.internal.ui.fix.MapCleanUpOptions;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.junit.jupiter.api.Test;

/** Direct unit tests for {@link HeadlessCleanUps}. */
class HeadlessCleanUpsTest {

	private static ICleanUp configured(ICleanUp cleanUp, Map<String, String> options) {
		cleanUp.setOptions(new MapCleanUpOptions(options));
		return cleanUp;
	}

	@Test
	void disabledCleanUpsRequireNoAstAndReturnNullFix() throws Exception {
		String source = """
				import java.io.ByteArrayInputStream;
				import java.io.IOException;
				import java.util.Date;
				class Example {
					void z() {}
					void a() throws IOException {
						ByteArrayInputStream in = new ByteArrayInputStream(new byte[0]);
						try {
							in.read();
						} finally {
							in.close();
						}
					}
				}
				""";
		CompilationUnit ast = CleanUpApplier.parse(source,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "Example.java");
		CleanUpContext ctx = new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) ast.getTypeRoot(), ast);
		for (ICleanUp cleanUp : new ICleanUp[]{
				HeadlessCleanUps.tryWithResource(),
				HeadlessCleanUps.organizeImports(),
				HeadlessCleanUps.sortMembers()
		}) {
			cleanUp.setOptions(new MapCleanUpOptions(Map.of()));
			assertThat(cleanUp.getRequirements().requiresAST()).isFalse();
			assertThat(cleanUp.createFix(ctx)).isNull();
		}
	}

	@Test
	void tryWithResourceConvertsCloseInFinallyAndSkipsCleanCode() {
		ICleanUp cleanUp = configured(HeadlessCleanUps.tryWithResource(),
				Map.of(CleanUpConstants.TRY_WITH_RESOURCE, "true"));
		assertThat(cleanUp.getRequirements().requiresAST()).isTrue();
		String source = """
				import java.io.ByteArrayInputStream;
				import java.io.IOException;
				class Example {
					int read(byte[] data) throws IOException {
						ByteArrayInputStream in = new ByteArrayInputStream(data);
						try {
							return in.read();
						} finally {
							in.close();
						}
					}
				}
				""";
		String cleaned = CleanUpApplier.apply(cleanUp, source);
		assertThat(cleaned).contains("try (in)").doesNotContain("finally");
		assertThat(CleanUpApplier.apply(cleanUp, cleaned)).isEqualTo(cleaned);
		String java8 = CleanUpApplier.apply(cleanUp, source,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("8"),
				new CleanUpDiagnostics(true), null);
		assertThat(java8).contains("try (ByteArrayInputStream in = new ByteArrayInputStream(data))");
	}

	@Test
	void organizeImportsHandlesNoImportsUnusedImportsWildcardsStaticAndModuleImports() throws Exception {
		ICleanUp cleanUp = configured(HeadlessCleanUps.organizeImports(),
				Map.of(CleanUpConstants.ORGANIZE_IMPORTS, "true"));
		assertThat(cleanUp.getRequirements().requiresAST()).isTrue();
		assertThat(cleanUp.getRequirements().getCompilerOptions()).isNotEmpty();

		// No imports -> createFix returns null directly.
		String noImports = "class Empty {}\n";
		CompilationUnit noImportsAst = CleanUpApplier.parse(noImports,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "Empty.java");
		assertThat(cleanUp.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) noImportsAst.getTypeRoot(), noImportsAst)))
				.isNull();
		assertThat(CleanUpApplier.apply(cleanUp, noImports)).isEqualTo(noImports);

		// Mixed regular, wildcard, static, static wildcard, unused, implicit, same-package,
		// java.lang wildcard (Character.*), Javadoc-only, custom-group, and unresolved external imports.
		String messy = """
				package demo;

				import net.custom.Thing;
				import java.util.Set;
				import java.lang.String;
				import java.lang.Character.%s;
				import demo.Peer;
				import java.io.%s;
				import static java.util.Collections.emptyList;
				import static java.lang.Math.%s;
				import java.util.Date;
				import java.util.Map;
				import com.external.CustomType;
				import com.unused.UnresolvedUnused;

				/** Mentions {@link Map} in Javadoc only. */
				class Example {
					Set<String> items = Set.of();
					Object list = emptyList();
					double v = sqrt(4.0);
					InputStream in;
					Subset subset;
					CustomType custom;
					Thing thing;
					Peer peer;
					String text;
				}
				""".formatted("*", "*", "*");
		String organized = CleanUpApplier.apply(cleanUp, messy,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null);
		assertThat(organized)
				.doesNotContain("java.util.Date")
				.doesNotContain("java.lang.String")
				.doesNotContain("demo.Peer")
				.doesNotContain("UnresolvedUnused")
				.contains("import java.lang.Character.*;")
				.contains("import java.util.Set;")
				.contains("import java.util.Map;")
				.contains("import java.io.*;")
				.contains("import static java.util.Collections.emptyList;")
				.contains("import static java.lang.Math.*;")
				.contains("import com.external.CustomType;")
				.contains("import net.custom.Thing;");
		assertThat(organized.indexOf("import static")).isLessThan(organized.indexOf("import java."));
		assertThat(organized.indexOf("import java.")).isLessThan(organized.indexOf("import com."));
		assertThat(organized.indexOf("import com.")).isLessThan(organized.indexOf("import net."));
		// Already organized -> createChange returns null directly.
		CompilationUnit orgAst = CleanUpApplier.parse(organized,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "Example.java");
		assertThat(cleanUp.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) orgAst.getTypeRoot(), orgAst))
				.createChange(null)).isNull();

		// Package name matching an unresolved import must not count as a reference; also tests start > 0.
		String pkgNamed = "package com.example.Token;\n\nimport com.other.Token;\n\nclass PkgNamed {}\n";
		assertThat(CleanUpApplier.apply(cleanUp, pkgNamed)).isEqualTo("package com.example.Token;\n\nclass PkgNamed {}\n");

		// Removing all imports consumes trailing blank lines cleanly; EOF without newline stays empty.
		String onlyUnused = "import java.util.Date;\n\nclass OnlyUnused {}\n";
		assertThat(CleanUpApplier.apply(cleanUp, onlyUnused)).isEqualTo("class OnlyUnused {}\n");
		assertThat(CleanUpApplier.apply(cleanUp, "import java.util.Date;")).isEqualTo("");

		// Unqualified default-package import exercises no-dot guard.
		String unqualified = "import RootType;\nclass UsesRoot { RootType r; }\n";
		assertThat(CleanUpApplier.apply(cleanUp, unqualified)).contains("import RootType;");

		// Exact output when keeping some imports preserves the blank line before class declaration.
		String bounded = """
				import java.util.List;
				import java.util.Date;
				import java.util.Set;

				class Bounded {
					List<String> list;
					Set<String> set;
				}
				""";
		assertThat(CleanUpApplier.apply(cleanUp, bounded)).isEqualTo("""
				import java.util.List;
				import java.util.Set;

				class Bounded {
					List<String> list;
					Set<String> set;
				}
				""");

		// Java 25 module import + unused wildcard (resolved types only so JDT emits IProblem.UnusedImport).
		String moduleUnused = """
				import module java.base;
				import java.io.%s;

				class ModUnused {
					List<String> list;
				}
				""".formatted("*");
		String moduleUnusedCleaned = CleanUpApplier.apply(cleanUp, moduleUnused,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null);
		assertThat(moduleUnusedCleaned).isEqualTo("""
				import module java.base;

				class ModUnused {
					List<String> list;
				}
				""");

		// Java 25 full 7-group ordering (static, java, javax, org, com, other, module).
		String moduleSource = """
				import module java.base;
				import net.other.Extra;
				import com.foo.Bar;
				import org.w3c.dom.Node;
				import javax.sql.DataSource;
				import java.util.List;
				import static java.lang.Math.max;

				class ModExample {
					int m = max(1, 2);
					List<String> list;
					DataSource ds;
					Node node;
					Bar bar;
					Extra extra;
				}
				""";
		String moduleCleaned = CleanUpApplier.apply(cleanUp, moduleSource,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null);
		assertThat(moduleCleaned).isEqualTo("""
				import static java.lang.Math.max;

				import java.util.List;

				import javax.sql.DataSource;

				import org.w3c.dom.Node;

				import com.foo.Bar;

				import net.other.Extra;

				import module java.base;

				class ModExample {
					int m = max(1, 2);
					List<String> list;
					DataSource ds;
					Node node;
					Bar bar;
					Extra extra;
				}
				""");
	}

	@Test
	void sortMembersSortsMethodsAndOptionallyFields() throws Exception {
		String source = """
				class Example {
					int b;
					int a;
					void z() {}
					void a() {}
				}
				""";
		ICleanUp methodsOnly = configured(HeadlessCleanUps.sortMembers(),
				Map.of(CleanUpConstants.SORT_MEMBERS, "true"));
		String sortedMethods = CleanUpApplier.apply(methodsOnly, source);
		assertThat(sortedMethods.indexOf("int b;")).isLessThan(sortedMethods.indexOf("int a;"));
		assertThat(sortedMethods.indexOf("void a()")).isLessThan(sortedMethods.indexOf("void z()"));
		// Already sorted -> createChange returns null directly.
		CompilationUnit sortedAst = CleanUpApplier.parse(sortedMethods,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "Example.java");
		assertThat(methodsOnly.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) sortedAst.getTypeRoot(), sortedAst))
				.createChange(null)).isNull();

		ICleanUp sortAll = configured(HeadlessCleanUps.sortMembers(),
				Map.of(CleanUpConstants.SORT_MEMBERS, "true", CleanUpConstants.SORT_MEMBERS_ALL, "true"));
		String sortedAll = CleanUpApplier.apply(sortAll, source);
		assertThat(sortedAll.indexOf("int a;")).isLessThan(sortedAll.indexOf("int b;"));
		assertThat(sortedAll.indexOf("void a()")).isLessThan(sortedAll.indexOf("void z()"));
	}

	@Test
	void privateConstructorIsInvocableViaReflection() throws Exception {
		Constructor<HeadlessCleanUps> ctor = HeadlessCleanUps.class.getDeclaredConstructor();
		assertThat(Modifier.isPrivate(ctor.getModifiers())).isTrue();
		ctor.setAccessible(true);
		assertThat(ctor.newInstance()).isNotNull();
	}
}
