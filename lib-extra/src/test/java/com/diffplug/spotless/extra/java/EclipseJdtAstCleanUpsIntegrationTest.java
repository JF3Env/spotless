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
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.diffplug.spotless.FormatterStep;
import com.diffplug.spotless.TestP2Provisioner;
import com.diffplug.spotless.TestProvisioner;

/**
 * End-to-end integration tests for all 27 headless AST cleanups through {@link EclipseJdtCleanUpStep}:
 * verifies transformation, strict-mode compliance, idempotency, {@code javac} compilation, and
 * identical runtime behavior before and after cleanup.
 */
class EclipseJdtAstCleanUpsIntegrationTest {

	@TempDir
	Path tempDir;

	static Stream<Arguments> astCleanUpCases() {
		return Stream.of(
				// --- ExpressionCleanUps ---
				Arguments.of("number_suffix", "17",
						"cleanup.number_suffix=true",
						"public class Demo { public static Object value() { long a = 42l; long b = 0x1fl; long c = 7L; return a + b + c; } }",
						"42L", 80L),
				Arguments.of("always_parentheses", "17",
						"cleanup.use_parentheses_in_expressions=true\ncleanup.always_use_parentheses_in_expressions=true",
						"public class Demo { public static Object value() { int a = 1, b = 2, c = 3; boolean f = a + b * c > 5; int r = a == 1 ? 10 : 20; return (f ? 1 : 0) + r; } }",
						"(b * c)", 11),
				Arguments.of("never_parentheses", "17",
						"cleanup.use_parentheses_in_expressions=true\ncleanup.never_use_parentheses_in_expressions=true",
						"public class Demo { public static Object value() { int a = (1), b = (2), c = (3); int x = ((a * b) + c) + ((a + b) + c); return (x); } }",
						"return x;", 11),
				Arguments.of("lazy_logical_operator", "17",
						"cleanup.lazy_logical_operator=true",
						"public class Demo { public static Object value() { boolean a = true, b = false, c = true; return (a & b & c) | (a | !b); } }",
						"&&", true),
				Arguments.of("push_down_negation", "17",
						"cleanup.push_down_negation=true",
						"public class Demo { public static Object value() { boolean a = true, b = false, c = true; int x = 3, y = 5; boolean r1 = !(a && !b && c); boolean r2 = !(x < y); boolean r3 = !(x == y); boolean r4 = !(!a); return r1 + \":\" + r2 + \":\" + r3 + \":\" + r4; } }",
						"x >= y", "false:false:true:true"),
				Arguments.of("strictly_equal_or_different", "17",
						"cleanup.strictly_equal_or_different=true",
						"public class Demo { public static Object value() { boolean a = true, b = false; boolean eq1 = (a && b) || (!a && !b); boolean xor1 = (a && !b) || (!a && b); boolean xor2 = (a || b) && (!b || !a); boolean eq2 = (a || !b) && (!a || b); return eq1 + \":\" + xor1 + \":\" + xor2 + \":\" + eq2; } }",
						"a == b", "false:true:true:false"),
				Arguments.of("ternary_operator", "17",
						"cleanup.ternary_operator=true",
						"public class Demo { public static Object value() { boolean c = true, x = false, y = true; boolean r1 = (c && x) || (!c && y); boolean r2 = (!c && x) || (y && c); return r1 + \":\" + r2; } }",
						"c ? x : y", "false:true"),
				Arguments.of("operand_factorization", "17",
						"cleanup.operand_factorization=true",
						"public class Demo { public static Object value() { boolean a = true, b = false, c = true; boolean r1 = (a && b) || (a && c); boolean r2 = (a || b) && (a || c); return r1 + \":\" + r2; } }",
						"a && (b || c)", "true:true"),

				// --- ControlFlowCleanUps ---
				Arguments.of("useless_return", "17",
						"cleanup.useless_return=true",
						"public class Demo { Demo() { return; } static void noop() { Runnable r = () -> { return; }; r.run(); return; } public static Object value() { new Demo(); noop(); return \"ok\"; } }",
						"noop();", "ok"),
				Arguments.of("useless_continue", "17",
						"cleanup.useless_continue=true",
						"public class Demo { public static Object value() { int s = 0; for (int i = 0; i < 3; i++) { s += i; continue; } for (int x : new int[]{1, 2}) { s += x; continue; } int w = 0; while (w < 1) { w++; continue; } do { w++; continue; } while (w < 2); return s + w; } }",
						"s += i;", 8),
				Arguments.of("unlooped_while", "17",
						"cleanup.unlooped_while=true",
						"public class Demo { public static Object value() { int x = 1; while (x > 0) { x += 5; break; } return x; } }",
						"if (x > 0)", 6),
				Arguments.of("unreachable_block", "17",
						"cleanup.unreachable_block=true",
						"public class Demo { public static Object value() { int x = 0; if (true) { x += 1; } else { x += 100; } if (false) { x += 100; } else { x += 2; } if (false) { x += 100; } return x; } }",
						"x += 2;", 3),
				Arguments.of("reduce_indentation", "17",
						"cleanup.reduce_indentation=true",
						"public class Demo { static int f(int n) { if (n > 0) { return n * 2; } else { int y = n - 1; return y; } } public static Object value() { return f(3) + f(-2); } }",
						"int y = n - 1;", 3),
				Arguments.of("merge_conditional_blocks", "17",
						"cleanup.merge_conditional_blocks=true",
						"public class Demo { static int f(int x) { if (x == 1) { return 9; } else if (x == 2) { return 9; } else { return 0; } } static int g(int x) { if (x == 1) { return 7; } else if (x == 2) { return 7; } return 0; } public static Object value() { return f(2) + g(1); } }",
						"x == 1 || x == 2", 16),
				Arguments.of("pull_up_assignment", "17",
						"cleanup.pull_up_assignment=true",
						"public class Demo { static int compute() { return 5; } public static Object value() { int x = 0; boolean flag = false; if ((x = compute()) > 3) { if (flag = true) { return x + (flag ? 1 : 0); } } return 0; } }",
						"x = compute();", 6),

				// --- ModernizationCleanUps ---
				Arguments.of("use_string_is_blank", "11",
						"cleanup.use_string_is_blank=true",
						"public class Demo { public static Object value() { String a = \"   \"; String b = \"x\"; return a.trim().isEmpty() + \":\" + b.strip().isEmpty(); } }",
						"a.isBlank()", "true:false"),
				Arguments.of("use_directly_map_method", "17",
						"cleanup.use_directly_map_method=true",
						"import java.util.*; public class Demo { public static Object value() { Map<String, Integer> m = new HashMap<>(); m.put(\"a\", 1); m.put(\"b\", 2); int sz = m.keySet().size(); boolean empty = m.values().isEmpty(); boolean hk = m.keySet().contains(\"a\"); boolean hv = m.values().contains(2); m.keySet().remove(\"b\"); int sz2 = m.entrySet().size(); m.entrySet().clear(); return sz + \":\" + empty + \":\" + hk + \":\" + hv + \":\" + sz2 + \":\" + m.isEmpty(); } }",
						"m.containsKey(\"a\")", "2:false:true:true:1:true"),
				Arguments.of("map_cloning", "17",
						"cleanup.map_cloning=true",
						"import java.util.*; public class Demo { public static Object value() { Map<String, Integer> src = Map.of(\"k\", 9); Map<String, Integer> copy = new HashMap<>(); copy.putAll(src); return copy.get(\"k\"); } }",
						"new HashMap<>(src)", 9),
				Arguments.of("primitive_parsing", "17",
						"cleanup.primitive_parsing=true",
						"public class Demo { public static Object value() { int a = Integer.valueOf(\"42\").intValue(); int b = Integer.valueOf(\"ff\", 16).intValue(); long c = new Long(\"10\").longValue(); boolean d = Boolean.valueOf(\"true\").booleanValue(); return a + b + c + (d ? 1 : 0); } }",
						"Integer.parseInt(\"42\")", 308L),
				Arguments.of("primitive_serialization", "17",
						"cleanup.primitive_serialization=true",
						"public class Demo { public static Object value() { int x = 7; char ch = 'Z'; return Integer.valueOf(x).toString() + new Character(ch).toString(); } }",
						"Integer.toString(x)", "7Z"),
				Arguments.of("use_unboxing", "17",
						"cleanup.use_unboxing=true",
						"public class Demo { static int ret(Integer n) { return n.intValue(); } public static Object value() { Integer a = 4; int b = a.intValue(); int c; c = a.intValue(); int sum = a.intValue() + 1; Boolean flag = Boolean.TRUE; int bonus = 0; if (flag.booleanValue()) { bonus = !Boolean.FALSE.booleanValue() ? 1 : 0; } return ret(a) + b + c + sum + bonus; } }",
						"int b = a;", 18),
				Arguments.of("objects_equals", "17",
						"cleanup.objects_equals=true",
						"public class Demo { final String a; Demo(String a) { this.a = a; } public boolean equals(Object o) { if (!(o instanceof Demo other)) return false; if (a == null) { if (other.a != null) return false; } else if (!a.equals(other.a)) return false; return true; } public static Object value() { String x = \"hi\", y = \"hi\"; boolean e1 = (x == y) || (x != null && x.equals(y)); boolean e2 = x == null ? y == null : x.equals(y); return e1 + \":\" + e2 + \":\" + new Demo(\"a\").equals(new Demo(\"a\")); } }",
						"Objects.equals(x, y)", "true:true:true"),
				Arguments.of("objects_hash", "17",
						"cleanup.hash=true",
						"import java.util.Objects; public class Demo { String name; int count; boolean active; float ratio; Demo(String n, int c, boolean a, float r) { name = n; count = c; active = a; ratio = r; } @Override public int hashCode() { final int prime = 31; int result = 1; result = prime * result + ((name == null) ? 0 : name.hashCode()); result = prime * result + count; result = prime * result + (active ? 1231 : 1237); result = prime * result + Float.floatToIntBits(ratio); return result; } public static Object value() { Demo d1 = new Demo(\"a\", 1, true, 2.5f); Demo d2 = new Demo(\"a\", 1, true, 2.5f); return d1.hashCode() == d2.hashCode(); } }",
						"Objects.hash(name, count, active, ratio)", true),
				Arguments.of("instanceof_keyword", "17",
						"cleanup.instanceof_keyword=true",
						"public class Demo { public static Object value() { Object o = \"hello\"; return String.class.isInstance(o) && !Integer.class.isInstance(o); } }",
						"o instanceof String", true),
				Arguments.of("string_join", "17",
						"cleanup.join=true",
						"import java.util.*; public class Demo { public static Object value() { List<String> list = List.of(\"a\", \"b\", \"c\"); StringBuilder sb = new StringBuilder(); for (String s : list) { if (sb.length() > 0) { sb.append(\",\"); } sb.append(s); } String r1 = sb.toString(); String[] arr = {\"x\", \"y\"}; StringBuilder sb2 = new StringBuilder(); for (String s : arr) { if (!sb2.isEmpty()) sb2.append(\"-\"); sb2.append(s); } return r1 + \"|\" + sb2.toString(); } }",
						"String.join(\",\", list)", "a,b,c|x-y"),
				Arguments.of("stringbuilder", "17",
						"cleanup.stringbuilder=true",
						"public class Demo { static String join(String a, String b) { String s = \"\"; s += a; s += b; String t = \"[\"; t += s; t += \"]\"; String u = a; u += b; u += \"!\"; return t + u; } public static Object value() { return join(\"hi\", \"ya\"); } }",
						"new StringBuilder()", "[hiya]hiya!"),
				Arguments.of("single_used_field", "17",
						"cleanup.single_used_field=true",
						"public class Demo { private int temp; int calc(int a) { this.temp = a * 2; return this.temp + 1; } public static Object value() { return new Demo().calc(4); } }",
						"int temp = a * 2;", 9));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("astCleanUpCases")
	void transformsCompilesPreservesRuntimeBehaviorAndIsIdempotent(
			String name, String javaVersion, String props, String before, String expectedFragment, Object expectedValue)
			throws Exception {
		assertThat(compileAndRun(before, javaVersion, name + "_before")).isEqualTo(expectedValue);
		EclipseJdtCleanUpStep.Builder builder = EclipseJdtCleanUpStep.createBuilder(
				TestProvisioner.mavenCentral(), TestP2Provisioner.defaultProvisioner());
		builder.setJavaVersion(javaVersion);
		builder.setStrict(true);
		builder.setPropertyPreferences(List.of(props));
		FormatterStep step = builder.build();

		File file = new File("Demo.java");
		String after = step.format(before, file);
		assertThat(after).as("%s should transform", name).isNotEqualTo(before);
		assertThat(after).as("%s output", name).contains(expectedFragment);
		assertThat(step.format(after, file)).as("%s idempotence", name).isEqualTo(after);
		assertThat(compileAndRun(after, javaVersion, name + "_after")).isEqualTo(expectedValue);
	}

	private Object compileAndRun(String source, String javaVersion, String dirName) throws Exception {
		Path srcDir = Files.createDirectories(tempDir.resolve(dirName + "_src"));
		Path outDir = Files.createDirectories(tempDir.resolve(dirName + "_out"));
		Path file = srcDir.resolve("Demo.java");
		Files.writeString(file, source);
		ByteArrayOutputStream diag = new ByteArrayOutputStream();
		int exit = ToolProvider.getSystemJavaCompiler().run(null, diag, diag,
				"--release", javaVersion, "-encoding", "UTF-8", "-proc:none", "-d", outDir.toString(), file.toString());
		assertThat(exit).as("javac failed:\n%s\nSource:\n%s", diag.toString(StandardCharsets.UTF_8), source).isZero();
		try (URLClassLoader loader = new URLClassLoader(new URL[]{outDir.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
			return loader.loadClass("Demo").getMethod("value").invoke(null);
		}
	}
}
