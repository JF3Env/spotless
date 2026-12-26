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
package com.diffplug.spotless.extra.java;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.diffplug.spotless.FormatterStep;
import com.diffplug.spotless.ResourceHarness;
import com.diffplug.spotless.TestP2Provisioner;
import com.diffplug.spotless.TestProvisioner;

/**
 * End-to-end verification of the full native Eclipse JDT cleanup catalogue and headless adapters.
 * Every case verifies transformation, strict-mode compliance, idempotency, and {@code javac}
 * compilation of the cleaned output.
 */
class EclipseJdtNativeCleanUpsTest extends ResourceHarness {

	static Stream<Arguments> nativeCleanUpCases() {
		return Stream.of(
				Arguments.of("use_blocks_always", "17",
						"cleanup.use_blocks=true\ncleanup.always_use_blocks=true",
						"public class Case { int f(boolean a) { if (a) return 1; return 0; } }",
						"if (a) {"),
				Arguments.of("use_blocks_never", "17",
						"cleanup.use_blocks=true\ncleanup.never_use_blocks=true",
						"public class Case { int f(boolean a) { if (a) { return 1; } return 0; } }",
						"if (a)\n\treturn 1;"),
				Arguments.of("add_missing_override_and_deprecated", "17",
						"cleanup.add_missing_annotations=true\ncleanup.add_missing_override_annotations=true\ncleanup.add_missing_override_annotations_interface_methods=true\ncleanup.add_missing_deprecated_annotations=true",
						"public class Case implements Runnable { /** @deprecated */ void old() {} public void run() {} public String toString() { return \"\"; } }",
						"@Override"),
				Arguments.of("unimplemented_methods", "17",
						"cleanup.add_missing_methods=true",
						"public class Case implements Runnable { }",
						"public void run()"),
				Arguments.of("make_type_abstract", "17",
						"cleanup.make_type_abstract_if_missing_method=true",
						"public class Case implements Runnable { }",
						"abstract class Case"),
				Arguments.of("remove_unnecessary_suppress_warnings", "17",
						"cleanup.remove_unnecessary_suppress_warnings=true",
						"public class Case { @SuppressWarnings(\"deprecation\") int f() { return 1; } }",
						"int f()"),
				Arguments.of("static_inner_class", "17",
						"cleanup.static_inner_class=true",
						"public class Case { private class Inner { int x = 1; } }",
						"static class Inner"),
				Arguments.of("add_missing_nls_tags", "17",
						"cleanup.add_missing_nls_tags=true",
						"public class Case { String s = \"hello\"; }",
						"//$NON-NLS-1$"),
				Arguments.of("remove_unnecessary_nls_tags", "17",
						"cleanup.remove_unnecessary_nls_tags=true",
						"public class Case { int x = 1; //$NON-NLS-1$\n}",
						"int x = 1;"),
				Arguments.of("comparing_on_criteria", "17",
						"cleanup.comparing_on_criteria=true",
						"import java.util.*; public class Case { Comparator<Date> c = (Date o1, Date o2) -> o1.toString().compareTo(o2.toString()); }",
						"Comparator.comparing(Date::toString)"),
				Arguments.of("use_switch", "17",
						"cleanup.switch=true",
						"public class Case { int f(int x) { if (x == 1) { return 10; } else if (x == 2) { return 20; } else if (x == 3) { return 30; } else { return 0; } } }",
						"switch (x)"),
				Arguments.of("use_switch_and_arrow_rules", "21",
						"cleanup.switch=true\ncleanup.convert_to_switch_expressions=true",
						"public class Case { int f(String m) { if (m.equals(\"a\")) { return 1; } if (m.equals(\"b\")) { return 2; } if (m.equals(\"c\")) { return 3; } return 0; } }",
						"case null, default ->"),
				Arguments.of("switch_for_instanceof_pattern", "21",
						"cleanup.switch_for_instanceof_pattern=true",
						"public class Case { int f(Object o) { if (o instanceof String s) { return s.length(); } else if (o instanceof Integer i) { return i; } else if (o instanceof Long l) { return (int) l.longValue(); } else { return 0; } } }",
						"switch (o)"),
				Arguments.of("iterator_to_for_loop", "17",
						"cleanup.convert_to_enhanced_for_loop=true",
						"import java.util.*; public class Case { int f(List<String> list) { int n = 0; Iterator<String> it = list.iterator(); while (it.hasNext()) { String s = it.next(); n += s.length(); } return n; } }",
						"for (String s : list)"),
				Arguments.of("try_with_resource", "17",
						"cleanup.try_with_resource=true",
						"import java.io.*; public class Case { int f(byte[] b) throws IOException { ByteArrayInputStream in = new ByteArrayInputStream(b); try { return in.read(); } finally { in.close(); } } }",
						"try (in)"),
				Arguments.of("break_loop", "17",
						"cleanup.break_loop=true",
						"public class Case { boolean f(int[] a) { boolean found = false; for (int x : a) { if (x == 5) { found = true; } } return found; } }",
						"break;"),
				Arguments.of("controlflow_merge", "17",
						"cleanup.controlflow_merge=true",
						"public class Case { int f(boolean a) { int r = 0; if (a) { r = 1; System.out.println(r); } else { r = 2; System.out.println(r); } return r; } }",
						"System.out.println(r)"),
				Arguments.of("do_while_rather_than_while", "17",
						"cleanup.do_while_rather_than_while=true",
						"public class Case { int f(int x) { int i = 0; while (i < 3) { i++; } return i; } }",
						"do {"),
				Arguments.of("else_if", "17",
						"cleanup.else_if=true",
						"public class Case { int f(boolean a, boolean b) { if (a) { return 1; } else { if (b) { return 2; } } return 0; } }",
						"else if (b)"),
				Arguments.of("embedded_if", "17",
						"cleanup.embedded_if=true",
						"public class Case { int f(boolean a, boolean b) { if (a) { if (b) { return 1; } } return 0; } }",
						"if (a && b)"),
				Arguments.of("pull_out_if_from_if_else", "17",
						"cleanup.pull_out_if_from_if_else=true",
						"public class Case { int f(boolean a, boolean b) { int r = 0; if (a) { if (b) { r = 1; } } else { if (b) { r = 2; } } return r; } }",
						"if (b)"),
				Arguments.of("redundant_falling_through_block_end", "17",
						"cleanup.redundant_falling_through_block_end=true",
						"public class Case { int f(int i) { if (0 < i) { System.out.println(i); return i + 10; } return i + 10; } }",
						"if (0 < i) {"),
				Arguments.of("if_condition", "17",
						"cleanup.if_condition=true",
						"public class Case { int f(boolean isValid) { int r = 0; if (isValid) { r = 1; } else if (!isValid) { r = -1; } return r; } }",
						"} else {"),
				Arguments.of("simplify_boolean_if_else", "17",
						"cleanup.simplify_boolean_if_else=true",
						"public class Case { boolean f(int i) { if (i > 0) { return true; } else { return false; } } }",
						"return i > 0;"),
				Arguments.of("overridden_assignment", "17",
						"cleanup.overridden_assignment=true\ncleanup.overridden_assignment_move_decl=true",
						"public class Case {\n\tString f() {\n\t\tString s = \"\";\n\t\ts = System.lineSeparator();\n\t\treturn s;\n\t}\n}\n",
						"String s = System.lineSeparator();"),
				Arguments.of("extract_increment", "17",
						"cleanup.extract_increment=true",
						"public class Case { int f(int x) { int y = x++; return y + x; } }",
						"x++;"),
				Arguments.of("use_autoboxing", "17",
						"cleanup.use_autoboxing=true",
						"public class Case { Integer f(int x) { Integer n = Integer.valueOf(x); return n; } }",
						"Integer n = x;"),
				Arguments.of("boolean_literal", "17",
						"cleanup.boolean_literal=true",
						"public class Case { boolean f() { return Boolean.TRUE; } }",
						"return true;"),
				Arguments.of("double_negation", "17",
						"cleanup.double_negation=true",
						"public class Case { boolean f(boolean a, boolean b) { return !a != !b; } }",
						"a ^ b"),
				Arguments.of("bitwise_conditional_expression", "17",
						"cleanup.bitwise_conditional_expression=true",
						"public class Case { boolean f(int x) { return (x & 2) > 0; } }",
						"(x & 2) != 0"),
				Arguments.of("evaluate_nullable", "17",
						"cleanup.evaluate_nullable=true",
						"public class Case { boolean f(Object o) { return o != null && o instanceof String; } }",
						"return o instanceof String;"),
				Arguments.of("standard_comparison", "17",
						"cleanup.standard_comparison=true",
						"public class Case { boolean f(String a, String b) { return a.compareTo(b) == 1; } }",
						"a.compareTo(b) > 0"),
				Arguments.of("invert_equals", "17",
						"cleanup.invert_equals=true",
						"public class Case { boolean f(String s) { return s.equals(\"ok\"); } }",
						"\"ok\".equals(s)"),
				Arguments.of("comparison_statement", "17",
						"cleanup.comparison_statement=true",
						"public class Case { int f(int i) { if (i != 123) { return i; } else { return 123; } } }",
						"return i;"),
				Arguments.of("no_string_creation", "17",
						"cleanup.no_string_creation=true",
						"public class Case { String f() { return new String(\"abc\"); } }",
						"return \"abc\";"),
				Arguments.of("plain_replacement", "17",
						"cleanup.plain_replacement=true",
						"public class Case { String f(String s) { return s.replaceAll(\"foo\", \"bar\"); } }",
						"s.replace(\"foo\", \"bar\")"),
				Arguments.of("substring", "17",
						"cleanup.substring=true",
						"public class Case { String f(String s) { return s.substring(1, s.length()); } }",
						"s.substring(1)"),
				Arguments.of("precompile_regex", "17",
						"cleanup.precompile_regex=true",
						"public class Case { boolean f(String a, String b) { String re = \"\\\\d+\"; return a.matches(re) && b.matches(re); } }",
						"Pattern.compile"),
				Arguments.of("system_property", "17",
						"cleanup.system_property=true\ncleanup.system_property_line_separator=true\ncleanup.system_property_boolean=true",
						"public class Case { String f() { int p = Integer.parseInt(System.getProperty(\"port\", \"0\")); long b = Long.parseLong(System.getProperty(\"big\", \"3000000000\")); boolean g = Boolean.parseBoolean(System.getProperty(\"flag\")); return System.getProperty(\"line.separator\") + p + b + g; } }",
						"Boolean.getBoolean(\"flag\")"),
				Arguments.of("arrays_fill", "17",
						"cleanup.arrays_fill=true",
						"public class Case { void f(int[] a) { for (int i = 0; i < a.length; i++) { a[i] = 7; } } }",
						"Arrays.fill(a, 7)"),
				Arguments.of("array_with_curly", "17",
						"cleanup.array_with_curly=true",
						"public class Case { int[] f() { int[] a = new int[] { 1, 2 }; return a; } }",
						"int[] a = { 1, 2 };"),
				Arguments.of("organize_imports", "17",
						"cleanup.organize_imports=true",
						"import java.util.Date;\nimport java.util.List;\npublic class Case { List<String> l; }\n",
						"import java.util.List;"),
				Arguments.of("sort_members", "17",
						"cleanup.sort_members=true\ncleanup.sort_members_all=true",
						"public class Case { int z; int a; void z() {} void a() {} }",
						"int a;"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("nativeCleanUpCases")
	void nativeCleanUpTransformsIdempotentlyAndCompiles(
			String name, String javaVersion, String properties, String before, String expectedFragment) throws Exception {
		EclipseJdtCleanUpStep.Builder builder = EclipseJdtCleanUpStep.createBuilder(
				TestProvisioner.mavenCentral(), TestP2Provisioner.defaultProvisioner());
		builder.setJavaVersion(javaVersion);
		builder.setStrict(true);
		builder.setPropertyPreferences(List.of(properties));
		FormatterStep step = builder.build();

		File file = setFile("Case.java").toContent(before);
		String after = step.format(before, file);
		assertThat(after).as("%s should transform input", name).isNotEqualTo(before);
		assertThat(after).as("%s output", name).contains(expectedFragment);
		assertThat(step.format(after, file)).as("%s should be idempotent", name).isEqualTo(after);

		setFile("Case.java").toContent(after);
		File outDir = newFolder("out_" + name);
		ByteArrayOutputStream diag = new ByteArrayOutputStream();
		int exit = ToolProvider.getSystemJavaCompiler().run(null, diag, diag,
				"--release", javaVersion, "-encoding", "UTF-8", "-proc:none", "-d", outDir.getPath(), file.getPath());
		assertThat(exit).as("%s javac failed:\n%s\nSource:\n%s", name, diag.toString(StandardCharsets.UTF_8), after).isZero();
	}

	@Test
	void eclipse439RunsWithoutJava50CleanUpCore() throws Exception {
		EclipseJdtCleanUpStep.Builder builder = EclipseJdtCleanUpStep.createBuilder(
				TestProvisioner.mavenCentral(), TestP2Provisioner.defaultProvisioner());
		builder.setVersion("4.39");
		builder.setStrict(true);
		builder.setPropertyPreferences(List.of("cleanup.use_blocks=true", "cleanup.always_use_blocks=true"));
		FormatterStep step = builder.build();
		String before = "public class Case { int f(boolean a) { if (a) return 1; return 0; } }";
		assertThat(step.format(before, new File("Case.java"))).contains("if (a) {");
	}

	@Test
	void fullExportedEclipseProfileRunsCleanlyInStrictMode() throws Exception {
		// Build a realistic full 158-key Eclipse 4.40 exported XML profile (including formatting
		// metadata, disabled masters with "true" radio subordinates, and a broad active cleanup set).
		StringBuilder xml = new StringBuilder();
		xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n");
		xml.append("<profiles version=\"2\">\n");
		xml.append("<profile kind=\"CleanUpProfile\" name=\"EclipseFull\" version=\"2\">\n");
		java.util.Set<String> enabled = java.util.Set.of(
				"cleanup.format_source_code", "cleanup.showwizard", "cleanup.remove_trailing_whitespaces",
				"cleanup.make_variable_declarations_final", "cleanup.make_local_variable_final",
				"cleanup.use_blocks", "cleanup.always_use_blocks",
				"cleanup.number_suffix", "cleanup.use_string_is_blank",
				"cleanup.use_directly_map_method", "cleanup.map_cloning",
				"cleanup.primitive_parsing", "cleanup.primitive_serialization",
				"cleanup.useless_return", "cleanup.useless_continue",
				"cleanup.objects_equals", "cleanup.instanceof_keyword",
				"cleanup.organize_imports", "cleanup.sort_members");
		java.util.Set<String> keys = new java.util.TreeSet<>();
		for (java.lang.reflect.Field field : org.eclipse.jdt.internal.corext.fix.CleanUpConstants.class.getFields()) {
			if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
				String value = (String) field.get(null);
				if (value != null && value.startsWith("cleanup.")) {
					keys.add(value);
				}
			}
		}
		keys.add(org.eclipse.jdt.internal.ui.fix.UnimplementedCodeCleanUpCore.MAKE_TYPE_ABSTRACT);
		for (String key : keys) {
			xml.append("<setting id=\"").append(key).append("\" value=\"").append(enabled.contains(key)).append("\"/>\n");
		}
		xml.append("</profile>\n</profiles>\n");

		File profile = setFile("FullEclipse440.xml").toContent(xml.toString());
		EclipseJdtCleanUpStep.Builder builder = EclipseJdtCleanUpStep.createBuilder(
				TestProvisioner.mavenCentral(), TestP2Provisioner.defaultProvisioner());
		builder.setJavaVersion("17");
		builder.setStrict(true);
		builder.setPreferences(List.of(profile));
		FormatterStep step = builder.build();

		String source = """
				import java.util.Date;
				import java.util.HashMap;
				import java.util.Map;

				public class FullCase {
					void z(String s, Map<String, Integer> src) {
						long n = 42l;
						if (s.strip().isEmpty())
							return;
						Map<String, Integer> m = new HashMap<>();
						m.putAll(src);
						int k = Integer.valueOf("7").intValue() + m.keySet().size();
						System.out.println(n + k);
						return;
					}

					boolean a(Object o, String x, String y) {
						return String.class.isInstance(o) && (x == null ? y == null : x.equals(y));
					}
				}
				""";
		File file = setFile("FullCase.java").toContent(source);
		String after = step.format(source, file);
		assertThat(after)
				.doesNotContain("java.util.Date")
				.contains("import java.util.Objects;")
				.contains("final long n = 42L;")
				.contains("s.isBlank()")
				.contains("new HashMap<>(src)")
				.contains("Integer.parseInt(\"7\")")
				.contains("m.size()")
				.contains("o instanceof String")
				.contains("Objects.equals(x, y)");
		assertThat(after.indexOf("boolean a(")).isLessThan(after.indexOf("void z("));
		assertThat(step.format(after, file)).isEqualTo(after);

		setFile("FullCase.java").toContent(after);
		File outDir = newFolder("out_full_profile");
		ByteArrayOutputStream diag = new ByteArrayOutputStream();
		int exit = ToolProvider.getSystemJavaCompiler().run(null, diag, diag,
				"--release", "17", "-encoding", "UTF-8", "-proc:none", "-d", outDir.getPath(), file.getPath());
		assertThat(exit).as("javac failed:\n%s\n%s", diag.toString(StandardCharsets.UTF_8), after).isZero();
	}

	@Test
	void realWorldEdgeCasesDoNotBreakOrLoseCode() throws Exception {
		EclipseJdtCleanUpStep.Builder builder = EclipseJdtCleanUpStep.createBuilder(
				TestProvisioner.mavenCentral(), TestP2Provisioner.defaultProvisioner());
		builder.setJavaVersion("17");
		builder.setStrict(true);
		builder.setPropertyPreferences(List.of(
				"cleanup.organize_imports=true",
				"cleanup.make_variable_declarations_final=true",
				"cleanup.make_local_variable_final=true",
				"cleanup.single_used_field=true",
				"cleanup.number_suffix=true",
				"cleanup.useless_return=true"));
		FormatterStep step = builder.build();

		// Unresolved external imports + Lombok-style annotated field + Unicode identifiers + CRLF + record + sealed.
		String realWorld = "import java.util.Date;\r\n"
				+ "import lombok.Getter;\r\n"
				+ "import com.acme.ExternalRepo;\r\n"
				+ "\r\n"
				+ "public sealed interface Café permits Café.Impl {\r\n"
				+ "\trecord Item(String nome) {}\r\n"
				+ "\tfinal class Impl implements Café {\r\n"
				+ "\t\t@Getter private ExternalRepo repo;\r\n"
				+ "\t\tvoid init(ExternalRepo r) {\r\n"
				+ "\t\t\trepo = r;\r\n"
				+ "\t\t\tlong preço = 10l;\r\n"
				+ "\t\t\tSystem.out.println(preço + \" \" + repo);\r\n"
				+ "\t\t\treturn;\r\n"
				+ "\t\t}\r\n"
				+ "\t}\r\n"
				+ "}\r\n";
		String cleaned = step.format(realWorld, new File("Café.java"));
		assertThat(cleaned)
				.doesNotContain("java.util.Date")
				.contains("import com.acme.ExternalRepo;")
				.contains("import lombok.Getter;")
				.contains("@Getter private ExternalRepo repo;")
				.contains("long preço = 10L;")
				.doesNotContain("return;")
				.doesNotContain("\r");
		assertThat(step.format(cleaned, new File("Café.java"))).isEqualTo(cleaned);

		// package-info.java & module-info.java
		String pkgInfo = "/** Package doc. */\n@Deprecated\npackage com.example;\n";
		assertThat(step.format(pkgInfo, new File("package-info.java"))).isEqualTo(pkgInfo);

		String modInfo = "module com.example {\n\trequires java.base;\n}\n";
		assertThat(step.format(modInfo, new File("module-info.java"))).isEqualTo(modInfo);

		// Broken syntax leaves source untouched in tolerant mode.
		builder.setStrict(false);
		String broken = "public class Broken { void f( { }";
		assertThat(builder.build().format(broken, new File("Broken.java"))).isEqualTo(broken);
	}
}
