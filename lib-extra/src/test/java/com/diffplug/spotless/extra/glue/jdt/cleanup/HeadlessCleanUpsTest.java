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
				HeadlessCleanUps.sortMembers(),
				HeadlessCleanUps.serialVersionId(),
				HeadlessCleanUps.typeParameters(),
				HeadlessCleanUps.variableDeclarationFinal(),
				HeadlessCleanUps.systemPropertyConstants()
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

		// Package annotations (e.g. @NullMarked in package-info.java) and package Javadoc keep their imports.
		String packageInfo = """
				/** See {@link List}. */
				@NullMarked
				package com.example.pkg;

				import java.util.Date;
				import java.util.List;

				import org.jspecify.annotations.NullMarked;
				""";
		assertThat(CleanUpApplier.apply(cleanUp, packageInfo,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), new java.io.File("package-info.java"))).isEqualTo("""
						/** See {@link List}. */
						@NullMarked
						package com.example.pkg;

						import java.util.List;

						import org.jspecify.annotations.NullMarked;
						""");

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
	void typeParametersPreservesTypeUseAnnotationsWhenRemovingRedundantArguments() throws Exception {
		String source = """
				import java.lang.annotation.ElementType;
				import java.lang.annotation.Target;
				import java.util.ArrayList;
				import java.util.HashMap;
				import java.util.LinkedHashMap;
				import java.util.List;
				import java.util.Map;

				class TypeArgExample {
					@Target(ElementType.TYPE_USE)
					@interface Nullable {}

					Map<String, @Nullable Object> annotated(Map<String, @Nullable Object> in) {
						int unusedLocal = 1;
						var copy = new LinkedHashMap<String, @Nullable Object>(in);
						var plain = new ArrayList<String>(List.of("a"));
						var nested = new HashMap<String, List<@Nullable Integer>>();
						plain.add(String.valueOf(nested.size()));
						return copy;
					}
				}
				""";
		ICleanUp remove = configured(HeadlessCleanUps.typeParameters(),
				Map.of(CleanUpConstants.REMOVE_REDUNDANT_TYPE_ARGUMENTS, "true"));
		String removed = CleanUpApplier.apply(remove, source,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null);
		assertThat(removed)
				.contains("new LinkedHashMap<String, @Nullable Object>(in)")
				.contains("new HashMap<String, List<@Nullable Integer>>()")
				.contains("new ArrayList<>(List.of(\"a\"))");
		assertThat(CleanUpApplier.apply(remove, removed)).isEqualTo(removed);

		ICleanUp insert = configured(HeadlessCleanUps.typeParameters(),
				Map.of(CleanUpConstants.INSERT_INFERRED_TYPE_ARGUMENTS, "true"));
		assertThat(insert.getRequirements().requiresAST()).isTrue();
		String withDiamond = """
				import java.util.ArrayList;
				import java.util.List;
				class DiamondExample {
					List<String> items() {
						List<String> list = new ArrayList<>();
						return list;
					}
				}
				""";
		CompilationUnit diamondAst = CleanUpApplier.parse(withDiamond,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "DiamondExample.java");
		CleanUpContext diamondCtx = new CleanUpContext(
				(org.eclipse.jdt.core.ICompilationUnit) diamondAst.getTypeRoot(), diamondAst);
		assertThat(insert.createFix(diamondCtx)).isNotNull();

		// When REMOVE_REDUNDANT_TYPE_ARGUMENTS is false, redundant args must not produce a fix.
		String redundantOnly = "import java.util.ArrayList; import java.util.List; class RedOnly { List<String> o = new ArrayList<String>(); }";
		CompilationUnit redAst = CleanUpApplier.parse(redundantOnly,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "RedOnly.java");
		assertThat(insert.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) redAst.getTypeRoot(), redAst)))
				.isNull();

		ICleanUp both = configured(HeadlessCleanUps.typeParameters(),
				Map.of(CleanUpConstants.INSERT_INFERRED_TYPE_ARGUMENTS, "true",
						CleanUpConstants.REMOVE_REDUNDANT_TYPE_ARGUMENTS, "true"));
		assertThat(both.createFix(diamondCtx)).isNotNull();
	}

	public static class FullSerialFixture implements java.io.Serializable, Cloneable, AutoCloseable {
		public static final int CONST = 7;
		private static final Object IGNORED = new Object();
		private transient int skipped;
		private int keptPrivate;
		public int zeta;
		public int alpha;
		public boolean flag;
		protected byte b;
		char c;
		short s;
		long l;
		float f;
		double d;
		String[] labels;

		static {
			System.getProperty("x");
		}

		public FullSerialFixture(String label) {
			this.labels = new String[]{label};
		}

		public FullSerialFixture() {}

		private FullSerialFixture(int ignored) {}

		@Override
		public void close() {}

		public int overload(String text) {
			return text.length();
		}

		public int overload() {
			return zeta;
		}

		public void zMethod() {}

		public void aMethod() {}

		private void hidden() {}
	}

	public static class NoClinitFixture implements java.io.Serializable {
		public static final int CONST = 42;
		public static int uninitialized;
		public Object instanceInit = new Object();
		public int value;

		{
			value = 1;
		}
	}

	public static class StaticMutableInitFixture implements java.io.Serializable {
		public static int counter = 1;
		public int x;
	}

	public static class StaticNonConstFinalFixture implements java.io.Serializable {
		public static final Object MARKER = new Object();
		public int x;
	}

	public static class StaticBlockOnlyFixture implements java.io.Serializable {
		public int x;

		static {
			System.getProperty("only-block");
		}
	}

	public static class NegativeSerialFixture implements java.io.Serializable {
		public String name;
		public int count;
	}

	@Test
	void serialVersionIdSupportsDefaultAndGeneratedHashHeadlessly() throws Exception {
		// Partial option combinations remain inactive.
		for (Map<String, String> inactive : java.util.List.of(
				Map.of(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID, "true"),
				Map.of(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_GENERATED, "true"),
				Map.of(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_DEFAULT, "true"))) {
			ICleanUp off = configured(HeadlessCleanUps.serialVersionId(), inactive);
			assertThat(off.getRequirements().requiresAST()).isFalse();
			assertThat(off.getRequirements().getCompilerOptions()).isNull();
			CompilationUnit ast = CleanUpApplier.parse("import java.io.Serializable; class A implements Serializable {}",
					com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "A.java");
			assertThat(off.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) ast.getTypeRoot(), ast)))
					.isNull();
		}

		ICleanUp generated = configured(HeadlessCleanUps.serialVersionId(),
				Map.of(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID, "true",
						CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_GENERATED, "true"));
		assertThat(generated.getRequirements().requiresAST()).isTrue();
		assertThat(generated.getRequirements().getCompilerOptions()).isNotEmpty();

		// Non-serializable class with another warning (unused local) produces null fix directly and no error.
		String plain = "class Plain { void m() { int unused = 1; } }\n";
		CompilationUnit plainAst = CleanUpApplier.parse(plain,
				CleanUpApplier.mergeCompilerOptions(generated), "Plain.java");
		assertThat(generated.createFix(new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) plainAst.getTypeRoot(), plainAst)))
				.isNull();
		assertThat(CleanUpApplier.apply(generated, plain,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null)).isEqualTo(plain);

		// Default 1L mode inserts 1L cleanly.
		ICleanUp defaultId = configured(HeadlessCleanUps.serialVersionId(),
				Map.of(CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID, "true",
						CleanUpConstants.ADD_MISSING_SERIAL_VERSION_ID_DEFAULT, "true"));
		assertThat(defaultId.getRequirements().requiresAST()).isTrue();
		String simpleSerializable = """
				import java.io.Serializable;
				class SimpleSer implements Serializable {}
				""";
		assertThat(CleanUpApplier.apply(defaultId, simpleSerializable,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null)).contains("private static final long serialVersionUID = 1L;");

		// Generated hashes match JVM ObjectStreamClass bit-for-bit across full, unsorted, clinit, non-clinit,
		// and both positive and negative serialVersionUID values.
		String fixturesSource = """
				package com.diffplug.spotless.extra.glue.jdt.cleanup;

				class HeadlessCleanUpsTest {
					public static class FullSerialFixture implements java.io.Serializable, Cloneable, AutoCloseable {
						public static final int CONST = 7;
						private static final Object IGNORED = new Object();
						private transient int skipped;
						private int keptPrivate;
						public int zeta;
						public int alpha;
						public boolean flag;
						protected byte b;
						char c;
						short s;
						long l;
						float f;
						double d;
						String[] labels;

						static {
							System.getProperty("x");
						}

						public FullSerialFixture(String label) {
							this.labels = new String[]{label};
						}

						public FullSerialFixture() {}

						private FullSerialFixture(int ignored) {}

						@Override
						public void close() {}

						public int overload(String text) {
							return text.length();
						}

						public int overload() {
							return zeta;
						}

						public void zMethod() {}

						public void aMethod() {}

						private void hidden() {}
					}

					public static class NoClinitFixture implements java.io.Serializable {
						public static final int CONST = 42;
						public static int uninitialized;
						public Object instanceInit = new Object();
						public int value;

						{
							value = 1;
						}
					}

					public static class StaticMutableInitFixture implements java.io.Serializable {
						public static int counter = 1;
						public int x;
					}

					public static class StaticNonConstFinalFixture implements java.io.Serializable {
						public static final Object MARKER = new Object();
						public int x;
					}

					public static class StaticBlockOnlyFixture implements java.io.Serializable {
						public int x;

						static {
							System.getProperty("only-block");
						}
					}

					public static class NegativeSerialFixture implements java.io.Serializable {
						public String name;
						public int count;
					}
				}
				""";
		String generatedOut = CleanUpApplier.apply(generated, fixturesSource,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), new java.io.File("HeadlessCleanUpsTest.java"));
		long fullId = java.io.ObjectStreamClass.lookup(FullSerialFixture.class).getSerialVersionUID();
		long noClinitId = java.io.ObjectStreamClass.lookup(NoClinitFixture.class).getSerialVersionUID();
		long staticMutableId = java.io.ObjectStreamClass.lookup(StaticMutableInitFixture.class).getSerialVersionUID();
		long staticNonConstId = java.io.ObjectStreamClass.lookup(StaticNonConstFinalFixture.class).getSerialVersionUID();
		long staticBlockOnlyId = java.io.ObjectStreamClass.lookup(StaticBlockOnlyFixture.class).getSerialVersionUID();
		long negativeId = java.io.ObjectStreamClass.lookup(NegativeSerialFixture.class).getSerialVersionUID();
		// Verify both positive and negative serialVersionUID paths were exercised.
		assertThat(java.util.List.of(fullId, noClinitId, staticMutableId, staticNonConstId, staticBlockOnlyId, negativeId))
				.anyMatch(id -> id < 0)
				.anyMatch(id -> id > 0);
		assertThat(generatedOut)
				.contains("private static final long serialVersionUID = " + fullId + "L;")
				.contains("private static final long serialVersionUID = " + noClinitId + "L;")
				.contains("private static final long serialVersionUID = " + staticMutableId + "L;")
				.contains("private static final long serialVersionUID = " + staticNonConstId + "L;")
				.contains("private static final long serialVersionUID = " + staticBlockOnlyId + "L;")
				.contains("private static final long serialVersionUID = " + negativeId + "L;");
		assertThat(CleanUpApplier.apply(generated, generatedOut,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), new java.io.File("HeadlessCleanUpsTest.java"))).isEqualTo(generatedOut);

		// Local/member Serializable subclass with static field without initializer and no clinit stays clean on re-run.
		assertThat(CleanUpApplier.apply(generated, generatedOut,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), new java.io.File("HeadlessCleanUpsTest.java"))).isEqualTo(generatedOut);
	}

	@Test
	void variableDeclarationFinalHandlesAllScopesAndOptions() throws Exception {
		// Inactive option combinations.
		for (Map<String, String> inactive : java.util.List.of(
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL, "true"),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS, "true"),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES, "true"),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS, "true"))) {
			ICleanUp off = configured(HeadlessCleanUps.variableDeclarationFinal(), inactive);
			assertThat(off.getRequirements().requiresAST()).isFalse();
			assertThat(CleanUpApplier.apply(off, "class X { private int a = 1; void m(int p) { int l = p; } }"))
					.doesNotContain("final");
		}

		// Parameters only (methods + explicitly typed lambdas; leaves locals, catch, enhanced-for, fields untouched).
		ICleanUp paramsOnly = configured(HeadlessCleanUps.variableDeclarationFinal(),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL, "true",
						CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PARAMETERS, "true"));
		assertThat(paramsOnly.getRequirements().requiresAST()).isTrue();
		String paramsSrc = """
				import java.lang.annotation.ElementType;
				import java.lang.annotation.Retention;
				import java.lang.annotation.RetentionPolicy;
				import java.lang.annotation.Target;
				import java.util.List;
				import java.util.function.Function;
				import jakarta.ws.rs.QueryParam;
				import org.jspecify.annotations.%s;
				import com.example.ExternalType;

				class ParamSample {
					@Retention(RetentionPolicy.RUNTIME)
					@Target(ElementType.TYPE_USE)
					@interface TypeOnly {}

					@Target({ElementType.METHOD, ElementType.TYPE_USE})
					@interface MethodAndTypeUse {}

					@Target({ElementType.PARAMETER, ElementType.TYPE_USE})
					@interface BothTargets {}

					@Target(ElementType.PARAMETER)
					@interface ParamOnly {}

					@Target(ElementType.CONSTRUCTOR)
					@interface OtherTarget {}

					@interface Untargeted {}

					private int field = 1;
					private int untouchedField = 99;

					void run(
							ExternalType ext,
							@Nullable String wild,
							@QueryParam("q") @Nullable String combo,
							@TypeOnly String typeOnly,
							@MethodAndTypeUse String methodAndType,
							@BothTargets String both,
							@ParamOnly String paramOnly,
							@OtherTarget String otherTarget,
							@Untargeted String untargeted,
							final String already,
							String _,
							int preInc,
							int preDec,
							int postInc,
							int postDec,
							int parenAssigned,
							int unaryRead) {
						++preInc;
						--preDec;
						postInc++;
						postDec--;
						(parenAssigned) = 1;
						int sign = -unaryRead + +unaryRead;
						Function<String, Integer> fn = (String s) -> s.length() + sign;
						for (var item : List.of("a")) {
							fn.apply(item);
						}
						try {
							field = 2;
						} catch (RuntimeException ex) {
							ex.getMessage();
						}
					}

					abstract static class Base {
						abstract void skipped(String p);
					}

					record Pair(String left, @Nullable String right) {}
				}
				""".formatted("*");
		String paramsOut = CleanUpApplier.apply(paramsOnly, paramsSrc,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), new java.io.File("ParamSample.java"));
		assertThat(paramsOut)
				.doesNotContain("final final")
				.contains("final ExternalType ext")
				.contains("final @Nullable String wild")
				.contains("@QueryParam(\"q\") final @Nullable String combo")
				.contains("final @TypeOnly String typeOnly")
				.contains("final @MethodAndTypeUse String methodAndType")
				.contains("@BothTargets final String both")
				.contains("@ParamOnly final String paramOnly")
				.contains("@OtherTarget final String otherTarget")
				.contains("@Untargeted final String untargeted")
				.contains("final String already")
				.doesNotContain("final String _")
				.doesNotContain("final int preInc")
				.doesNotContain("final int preDec")
				.doesNotContain("final int postInc")
				.doesNotContain("final int postDec")
				.doesNotContain("final int parenAssigned")
				.contains("final int unaryRead)")
				.contains("(final String s) ->")
				.doesNotContain("private final int field")
				.doesNotContain("private final int untouchedField")
				.doesNotContain("final int sign")
				.doesNotContain("for (final var item")
				.doesNotContain("catch (final RuntimeException")
				.doesNotContain("skipped(final String")
				.doesNotContain("record Pair(final");
		// Clean input returns null fix directly (kills !visitor.changed mutant).
		CompilationUnit cleanParamsAst = CleanUpApplier.parse(paramsOut,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"), "ParamSample.java");
		assertThat(paramsOnly.createFix(
				new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) cleanParamsAst.getTypeRoot(), cleanParamsAst)))
				.isNull();

		// FQN org.jspecify.annotations.Nullable without any jspecify import + unrelated wildcard import + non-jspecify @Nullable.
		String fqnAndWildcard = """
				import java.util.%s;
				import javax.annotation.Nullable;
				class FqnOnly {
					void m(@org.jspecify.annotations.Nullable String a, @Nullable String b, List<String> c) {
						c.isEmpty();
					}
				}
				""".formatted("*");
		String fqnOut = CleanUpApplier.apply(paramsOnly, fqnAndWildcard,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null);
		assertThat(fqnOut)
				.contains("final @org.jspecify.annotations.Nullable String a")
				.contains("@Nullable final String b")
				.contains("final List<String> c");

		// Also test single org.jspecify import + unresolved method param write + anonymous unresolved type inside lambda (null resolveBinding).
		String singleImport = """
				import org.jspecify.annotations.Nullable;
				class SingleImport {
					void m(@Nullable String a, UnknownType b) {
						b = null;
						String _ = a;
						Runnable r = () -> {
							new UnknownCallback() {
								public void onEvent(int ok, final int kept, int changed) {
									changed = ok + kept;
								}
							};
						};
						r.run();
					}
				}
				""";
		String singleOut = CleanUpApplier.apply(paramsOnly, singleImport,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null);
		assertThat(singleOut)
				.doesNotContain("final final")
				.contains("void m(final @Nullable String a, UnknownType b)")
				.doesNotContain("final UnknownType b")
				.contains("public void onEvent(final int ok, final int kept, int changed)")
				.doesNotContain("final int changed");
		assertThat(CleanUpApplier.apply(paramsOnly, singleOut,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null)).isEqualTo(singleOut);

		// Locals only (blocks, switch, classic for, enhanced-for, catch; leaves params and fields untouched).
		ICleanUp localsOnly = configured(HeadlessCleanUps.variableDeclarationFinal(),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL, "true",
						CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_LOCAL_VARIABLES, "true"));
		assertThat(localsOnly.getRequirements().requiresAST()).isTrue();
		String localsSrc = """
				import java.io.ByteArrayInputStream;
				import java.util.List;
				import java.util.function.Function;
				class LocalSample {
					private int field = 1;
					void run(int param) throws Exception {
						int fixed = 1;
						final int already = 2;
						int uninit;
						uninit = 3;
						int uninitUnread;
						int written = 0;
						written = 4;
						int[] arr = new int[1];
						arr[0] = 5;
						Function<String, Integer> fn = (String s) -> s.length();
						int _ = 5;
						int multiA = 1, multiB = 2;
						multiB = 3;
						try (var res = new ByteArrayInputStream(new byte[0])) {
							res.read();
						}
						for (int i = 0; i < 1; i++) {
							int inside = i;
						}
						for (int j = 0; j < 1; ) {
							break;
						}
						for (int a = 0, b = 1; a < b; ) {
							break;
						}
						for (int _ = 0; fixed > 10; ) {
							break;
						}
						for (final int k = 0; k < 0; ) {
							break;
						}
						for (var item : List.of("a")) {
							item.length();
						}
						for (var _ : List.of("a")) {
							fixed++;
						}
						switch (param) {
						case 1:
							int inSwitch = 7;
							int inSwitchWritten = 8;
							inSwitchWritten++;
							break;
						}
						Object obj = "hi";
						int patLen = switch (obj) {
						case String text -> text.length();
						case Integer num -> {
							num = 0;
							yield num;
						}
						default -> 0;
						};
						if (obj instanceof String matched && !matched.isEmpty()) {
							patLen += matched.length();
						}
						try {
							if (already > uninit + written + multiA + multiB + fn.apply("a") + patLen) {
								field++;
							}
						} catch (RuntimeException ex) {
							ex.getMessage();
						}
					}
				}
				""";
		String localsOut = CleanUpApplier.apply(localsOnly, localsSrc,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null);
		assertThat(localsOut)
				.doesNotContain("final final")
				.doesNotContain("private final int field")
				.doesNotContain("void run(final int param)")
				.doesNotContain("(final String s)")
				.doesNotContain("try (final var res")
				.doesNotContain("final int fixed = 1;")
				.contains("final int already = 2;")
				.doesNotContain("final int uninit;")
				.doesNotContain("final int uninitUnread;")
				.doesNotContain("final int written = 0;")
				.contains("final int[] arr = new int[1];")
				.doesNotContain("final int _ = 5;")
				.doesNotContain("final int multiA = 1")
				.doesNotContain("for (final int i = 0")
				.contains("final int inside = i;")
				.contains("for (final int j = 0; j < 1; )")
				.doesNotContain("for (final int a = 0")
				.doesNotContain("for (final int _ = 0")
				.contains("for (final int k = 0; k < 0; )")
				.contains("for (final var item : List.of(\"a\"))")
				.doesNotContain("for (final var _ :")
				.contains("final int inSwitch = 7;")
				.doesNotContain("final int inSwitchWritten = 8;")
				.contains("case final String text ->")
				.doesNotContain("case final Integer num")
				.contains("instanceof final String matched")
				.contains("catch (final RuntimeException ex)");
		assertThat(CleanUpApplier.apply(localsOnly, localsOut,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.compilerOptions("25"),
				new CleanUpDiagnostics(true), null)).isEqualTo(localsOut);

		// Private fields only (covers modifiers, annotations, mutable types, writes via SimpleName/FieldAccess/QualifiedName, anonymous classes).
		ICleanUp fieldsOnly = configured(HeadlessCleanUps.variableDeclarationFinal(),
				Map.of(CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL, "true",
						CleanUpConstants.VARIABLE_DECLARATIONS_USE_FINAL_PRIVATE_FIELDS, "true"));
		assertThat(fieldsOnly.getRequirements().requiresAST()).isTrue();
		String fieldsSrc = """
				@SuppressWarnings("all")
				public class FieldSample {
					private int fixed = 1;
					private final int already = 2;
					private static int staticField = 3;
					private volatile int volatileField = 4;
					private transient int transientField = 5;
					int packageField = 6;
					private int uninitialized;
					private int uninitNeverWritten;
					@Deprecated
					private int annotated = 7;
					private int directWrite = 8;
					private int thisWrite = 9;
					private int qualifiedWrite = 10;
					private UnknownType unresolvedWrite = null;

					void mutate(FieldSample other, int param) {
						int local = param;
						directWrite = local;
						this.thisWrite = 1;
						other.qualifiedWrite = 2;
						unresolvedWrite = null;
						uninitialized = 3;
						undeclaredTarget = 4;
						Object anon = new Object() {
							private int innerFixed = 42;
						};
						anon.toString();
					}

					@lombok.Data
					static class MutableDto {
						private int dtoField = 1;
					}
				}
				""";
		String fieldsOut = CleanUpApplier.apply(fieldsOnly, fieldsSrc,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null);
		assertThat(fieldsOut)
				.doesNotContain("final final")
				.contains("private final int fixed = 1;")
				.contains("private final int already = 2;")
				.doesNotContain("private static final int staticField")
				.doesNotContain("private final static int staticField")
				.doesNotContain("final volatile int volatileField")
				.doesNotContain("volatile final int volatileField")
				.doesNotContain("final transient int transientField")
				.doesNotContain("transient final int transientField")
				.doesNotContain("final int packageField")
				.doesNotContain("final int uninitialized")
				.doesNotContain("final int uninitNeverWritten")
				.doesNotContain("final int annotated")
				.doesNotContain("final int directWrite")
				.doesNotContain("final int thisWrite")
				.doesNotContain("final int qualifiedWrite")
				.doesNotContain("final UnknownType unresolvedWrite")
				.contains("private final int innerFixed = 42;")
				.doesNotContain("final int dtoField")
				.doesNotContain("final FieldSample other")
				.doesNotContain("final int param")
				.doesNotContain("final int local");
		assertThat(CleanUpApplier.apply(fieldsOnly, fieldsOut)).isEqualTo(fieldsOut);
	}

	@Test
	void systemPropertyConstantsDelegatesSafePropertiesAndDisablesBoxedRewrites() throws Exception {
		String lineSep = "class SysProps { String sep() { return System.getProperty(\"line.separator\"); } }\n";
		CompilationUnit sepAst = CleanUpApplier.parse(lineSep,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "SysProps.java");
		CleanUpContext sepCtx = new CleanUpContext((org.eclipse.jdt.core.ICompilationUnit) sepAst.getTypeRoot(), sepAst);

		ICleanUp masterOff = configured(HeadlessCleanUps.systemPropertyConstants(), Map.of(
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY, "false",
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR, "true"));
		assertThat(masterOff.getRequirements().requiresAST()).isFalse();
		assertThat(masterOff.createFix(sepCtx)).isNull();

		ICleanUp subKeyOff = configured(HeadlessCleanUps.systemPropertyConstants(), Map.of(
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY, "true",
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR, "false",
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_PATH_SEPARATOR, "true"));
		assertThat(subKeyOff.getRequirements().requiresAST()).isTrue();
		assertThat(subKeyOff.createFix(sepCtx)).isNull();

		ICleanUp cleanUp = configured(HeadlessCleanUps.systemPropertyConstants(), Map.of(
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY, "true",
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_LINE_SEPARATOR, "true",
				CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED, "true"));
		assertThat(cleanUp.getRequirements().requiresAST()).isTrue();
		assertThat(cleanUp.createFix(sepCtx)).isNotNull();

		String boxedOnly = """
				class BoxedProps {
					int port() { return Integer.parseInt(System.getProperty("port", "0")); }
					long big() { return Long.parseLong(System.getProperty("big", "3000000000")); }
					int bad() { return Integer.parseInt(System.getProperty("bad", "not-a-number")); }
					boolean flag() { return Boolean.parseBoolean(System.getProperty("flag")); }
				}
				""";
		assertThat(CleanUpApplier.apply(cleanUp, boxedOnly,
				com.diffplug.spotless.extra.glue.jdt.cleanup.CleanUpConstants.DEFAULT_COMPILER_OPTIONS,
				new CleanUpDiagnostics(true), null)).isEqualTo(boxedOnly);
	}

	@Test
	void privateConstructorIsInvocableViaReflection() throws Exception {
		Constructor<HeadlessCleanUps> ctor = HeadlessCleanUps.class.getDeclaredConstructor();
		assertThat(Modifier.isPrivate(ctor.getModifiers())).isTrue();
		ctor.setAccessible(true);
		assertThat(ctor.newInstance()).isNotNull();
	}
}
