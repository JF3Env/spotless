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
 * End-to-end integration tests for all 38 headless AST cleanups and all 20 safety regression guards
 * through {@link EclipseJdtCleanUpStep}: verifies transformation, strict-mode compliance,
 * idempotency, {@code javac} compilation, and identical runtime behavior before and after cleanup.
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
				Arguments.of("bitwise_conditional_expression", "17",
						"cleanup.bitwise_conditional_expression=true",
						"public class Demo { public static Object value() { int x = 6; return ((x & 2) > 0) + \":\" + (0 < (1 & x)); } }",
						"(x & 2) != 0", "true:false"),
				Arguments.of("invert_equals", "17",
						"cleanup.invert_equals=true",
						"public class Demo { static final String KEY = \"ok\"; public static Object value() { String s = \"ok\"; return s.equals(\"ok\") + \":\" + s.equalsIgnoreCase(KEY) + \":\" + s.equals(\"o\" + \"k\"); } }",
						"\"ok\".equals(s)", "true:true:true"),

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
				Arguments.of("return_expression", "17",
						"cleanup.return_expression=true",
						"public class Demo { static int calc(int x) { int r = x * 3 + 1; return r; } public static Object value() { return calc(4); } }",
						"return x * 3 + 1;", 13),
				Arguments.of("embedded_if", "17",
						"cleanup.embedded_if=true",
						"public class Demo { static int f(boolean a, boolean b) { if (a) { if (b) { return 7; } } return 0; } public static Object value() { return f(true, true) + f(true, false); } }",
						"if (a && b)", 7),
				Arguments.of("extract_increment", "17",
						"cleanup.extract_increment=true",
						"public class Demo { public static Object value() { int x = 2; int a = x++; int b = ++x; return a + \":\" + b + \":\" + x; } }",
						"x++;", "2:4:4"),
				Arguments.of("controlflow_merge", "17",
						"cleanup.controlflow_merge=true",
						"public class Demo { static int f(boolean a) { int r = 0; if (a) { r = 1; r += 10; } else { r = 2; r += 10; } return r; } public static Object value() { return f(true) + \":\" + f(false); } }",
						"r += 10;", "11:12"),
				Arguments.of("pull_out_if_from_if_else", "17",
						"cleanup.pull_out_if_from_if_else=true",
						"public class Demo { static int f(boolean a, boolean b) { int r = 0; if (a) { if (b) { r = 1; } } else { if (b) { r = 2; } } return r; } public static Object value() { return f(true, true) + \":\" + f(false, true) + \":\" + f(true, false); } }",
						"if (b)", "1:2:0"),
				Arguments.of("break_loop", "17",
						"cleanup.break_loop=true",
						"public class Demo { public static Object value() { int[] nums = {1, 5, 9}; boolean found = false; for (int x : nums) { if (x == 5) { found = true; } } return found; } }",
						"break;", true),
				Arguments.of("switch_and_arrow_rules", "21",
						"cleanup.switch=true\ncleanup.convert_to_switch_expressions=true",
						"public class Demo { static int status(String m) { if (m.equals(\"busy\")) { return 429; } if (m.equals(\"gone\")) { return 410; } if (m.equals(\"ok\")) { return 200; } return 500; } public static Object value() { return status(\"busy\") + \":\" + status(\"ok\") + \":\" + status(\"other\"); } }",
						"case null, default ->", "429:200:500"),

				// --- ModernizationCleanUps ---
				Arguments.of("use_string_is_blank", "11",
						"cleanup.use_string_is_blank=true",
						"public class Demo { public static Object value() { String a = \"   \"; String b = \"x\"; return a.strip().isEmpty() + \":\" + b.stripTrailing().isEmpty(); } }",
						"a.isBlank()", "true:false"),
				Arguments.of("use_directly_map_method", "17",
						"cleanup.use_directly_map_method=true",
						"import java.util.*; public class Demo { public static Object value() { Map<String, Integer> m = new HashMap<>(); m.put(\"a\", 1); m.put(\"b\", 2); int sz = m.keySet().size(); boolean empty = m.values().isEmpty(); boolean hk = m.keySet().contains(\"a\"); boolean hv = m.values().contains(2); m.keySet().remove(\"b\"); int sz2 = m.entrySet().size(); m.entrySet().clear(); return sz + \":\" + empty + \":\" + hk + \":\" + hv + \":\" + sz2 + \":\" + m.isEmpty(); } }",
						"m.containsKey(\"a\")", "2:false:true:true:1:true"),
				Arguments.of("map_cloning", "17",
						"cleanup.map_cloning=true",
						"import java.util.*; public class Demo { public static Object value() { Map<String, Integer> src = Map.of(\"k\", 9); Map<String, Integer> copy = new HashMap<>(); copy.putAll(src); return copy.get(\"k\"); } }",
						"new HashMap<>(src)", 9),
				Arguments.of("collection_cloning", "17",
						"cleanup.collection_cloning=true",
						"import java.util.*; public class Demo { public static Object value() { List<String> src = List.of(\"a\", \"b\"); List<String> copy = new ArrayList<>(); copy.addAll(src); return copy.toString(); } }",
						"new ArrayList<>(src)", "[a, b]"),
				Arguments.of("system_property_boolean", "17",
						"cleanup.system_property=true\ncleanup.system_property_boolean=true",
						"public class Demo { public static Object value() { return Boolean.parseBoolean(System.getProperty(\"spotless.test.unset.flag\")); } }",
						"Boolean.getBoolean(\"spotless.test.unset.flag\")", false),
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
						"import java.util.*; public class Demo { public static Object value() { List<String> list = List.of(\"\", \"b\", \"c\"); StringBuilder sb = new StringBuilder(); boolean first = true; for (String s : list) { if (first) { first = false; } else { sb.append(\",\"); } sb.append(s); } String r1 = sb.toString(); String[] arr = {\"x\", \"y\"}; StringBuilder sb2 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) sb2.append(\"-\"); sb2.append(arr[i]); } return r1 + \"|\" + sb2.toString(); } }",
						"String.join(\",\", list)", ",b,c|x-y"),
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

	static Stream<Arguments> regressionSafetyCases() {
		return Stream.of(
				// #4: IEEE-754 NaN negation must stay !(d < 1.0), never d >= 1.0
				Arguments.of("issue_04_nan_push_down_negation", "17",
						"cleanup.push_down_negation=true",
						"public class Demo { public static Object value() { double d = Double.NaN; return !(d < 1.0); } }",
						"!(d < 1.0)", true),
				// #5: boxed == boxed and var unboxing must remain semantically identical
				Arguments.of("issue_05_boxed_equality_and_var_unboxing", "17",
						"cleanup.use_unboxing=true",
						"public class Demo { static String tag(int x) { return \"prim\"; } static String tag(Object x) { return \"obj\"; } public static Object value() { Integer a = Integer.valueOf(1000); Integer b = Integer.valueOf(1000); var v = a.intValue(); return (a.intValue() == b.intValue()) + \":\" + tag(v); } }",
						"a.intValue() == b.intValue()", "true:prim"),
				// #6: Arrays.hashCode must not be rewritten into Objects.hash
				Arguments.of("issue_06_arrays_hashcode", "17",
						"cleanup.hash=true",
						"import java.util.Arrays; public class Demo { byte[] data; Demo(byte[] d) { data = d; } @Override public int hashCode() { final int prime = 31; int result = 1; result = prime * result + Arrays.hashCode(data); return result; } public static Object value() { return new Demo(new byte[]{1, 2}).hashCode() == new Demo(new byte[]{1, 2}).hashCode(); } }",
						"Arrays.hashCode(data)", true),
				// #7: stringbuilder RHS self-reference and unrelated member names stay intact
				Arguments.of("issue_07_stringbuilder_self_ref_and_members", "17",
						"cleanup.stringbuilder=true",
						"public class Demo { static class H { String s = \"H\"; String s() { return \"M\"; } } public static Object value() { String s = \"a\"; s += s.toUpperCase(); s += \"!\"; H h = new H(); return s + h.s + h.s(); } }",
						"s += s.toUpperCase();", "aA!HM"),
				// #8: trim().isEmpty() diverges from isBlank() on ASCII control chars and Unicode whitespace
				Arguments.of("issue_08_trim_vs_isblank", "11",
						"cleanup.use_string_is_blank=true",
						"public class Demo { public static Object value() { return \"\\u0000\".trim().isEmpty() + \":\" + \"\\u2000\".trim().isEmpty(); } }",
						".trim().isEmpty()", "true:false"),
				// #9: sb.length() > 0 diverges from String.join on leading empty element
				Arguments.of("issue_09_string_join_leading_empty", "17",
						"cleanup.join=true",
						"import java.util.List; public class Demo { public static Object value() { List<String> items = List.of(\"\", \"a\"); StringBuilder sb = new StringBuilder(); for (String s : items) { if (sb.length() > 0) sb.append(\",\"); sb.append(s); } return sb.toString(); } }",
						"sb.length() > 0", "a"),
				// #10: TreeMap/TreeSet/PriorityQueue must not inherit custom comparators
				Arguments.of("issue_10_comparator_cloning_safety", "17",
						"cleanup.map_cloning=true\ncleanup.collection_cloning=true",
						"import java.util.*; public class Demo { public static Object value() { SortedMap<String, Integer> sm = new TreeMap<>(Comparator.reverseOrder()); sm.put(\"a\", 1); sm.put(\"b\", 2); TreeMap<String, Integer> tm = new TreeMap<>(); tm.putAll(sm); SortedSet<String> ss = new TreeSet<>(Comparator.reverseOrder()); ss.addAll(List.of(\"a\", \"b\")); TreeSet<String> ts = new TreeSet<>(); ts.addAll(ss); PriorityQueue<String> spq = new PriorityQueue<>(Comparator.reverseOrder()); spq.addAll(List.of(\"a\", \"b\")); PriorityQueue<String> pq = new PriorityQueue<>(); pq.addAll(spq); return tm.firstKey() + \":\" + ts.first() + \":\" + pq.peek(); } }",
						"tm.putAll(sm);", "a:a:a"),
				// #11: system_property_boolean must not rewrite Integer/Long or crash strict mode on invalid defaults
				Arguments.of("issue_11_system_property_boxed_safety", "17",
						"cleanup.system_property=true\ncleanup.system_property_boolean=true",
						"public class Demo { public static Object value() { int p = Integer.parseInt(System.getProperty(\"spotless.test.missing.int\", \"0\")); long b = Long.parseLong(System.getProperty(\"spotless.test.missing.long\", \"3000000000\")); boolean caught = false; try { Integer.parseInt(System.getProperty(\"spotless.test.missing.bad\", \"not-a-number\")); } catch (NumberFormatException e) { caught = true; } return p + \":\" + b + \":\" + caught; } }",
						"Integer.parseInt(", "0:3000000000:true"),
				// #12: signed MSB bitwise > 0 must not become != 0
				Arguments.of("issue_12_signed_msb_bitwise", "17",
						"cleanup.bitwise_conditional_expression=true",
						"public class Demo { public static Object value() { int x = 0x8000_0000; return (x & 0x8000_0000) > 0; } }",
						"(x & 0x8000_0000) > 0", false),
				// #13: merge_conditional_blocks preserves pattern variables
				Arguments.of("issue_13_merge_conditional_patterns", "17",
						"cleanup.merge_conditional_blocks=true",
						"public class Demo { static int len(Object a, Object b) { if (a instanceof String s) { return s.length(); } else if (b instanceof String s) { return s.length(); } return 0; } public static Object value() { return len(1, \"hi\"); } }",
						"else if (b instanceof String s)", 2),
				// #14: operand_factorization must not reorder side-effecting non-passive operands
				Arguments.of("issue_14_operand_factorization_side_effect", "17",
						"cleanup.operand_factorization=true",
						"public class Demo { static boolean flag; static boolean setTrue() { flag = true; return true; } static boolean boom() { throw new AssertionError(); } public static Object value() { flag = false; return (flag || setTrue()) && (flag || boom()); } }",
						"(flag || setTrue()) && (flag || boom())", true),
				// #15: pull_up_assignment must not pull up static/volatile field assignments
				Arguments.of("issue_15_pull_up_volatile_field", "17",
						"cleanup.pull_up_assignment=true",
						"public class Demo { static volatile int v; public static Object value() { if ((v = 7) > 0) { return v; } return 0; } }",
						"if ((v = 7) > 0)", 7),
				// #16: switch + convert_to_switch_expressions handles null safely via arrow rules
				Arguments.of("issue_16_switch_null_arrow_rules", "21",
						"cleanup.switch=true\ncleanup.convert_to_switch_expressions=true",
						"public class Demo { static int status(String m) { if (m == null) { return 0; } if (m.equals(\"a\")) { return 1; } if (m.equals(\"b\")) { return 2; } if (m.equals(\"c\")) { return 3; } return 9; } public static Object value() { return status(null) + \":\" + status(\"b\") + \":\" + status(\"z\"); } }",
						"case null, default ->", "0:2:9"),
				// #17: return_expression preserves @SuppressWarnings on returned local variable
				Arguments.of("issue_17_return_expression_suppress_warnings", "17",
						"cleanup.return_expression=true",
						"import java.util.*; public class Demo { @SuppressWarnings(\"unchecked\") static List<String> cast(Object o) { @SuppressWarnings(\"unchecked\") List<String> list = (List<String>) o; return list; } public static Object value() { return cast(List.of(\"ok\")).get(0); } }",
						"@SuppressWarnings(\"unchecked\") List<String> list", "ok"),
				// #18: embedded_if preserves text block and outer comment
				Arguments.of("issue_18_embedded_if_text_block_comment", "17",
						"cleanup.embedded_if=true",
						"public class Demo { static String f(boolean a, boolean b) { if (a) { // keep comment\n if (b) { return \"\"\"\n  indented\n\"\"\"; } } return \"\"; } public static Object value() { return f(true, true); } }",
						"// keep comment", "  indented\n"),
				// #19: invert_equals preserves side-effect order and avoids infinite recursion in equals()
				Arguments.of("issue_19_invert_equals_order_and_recursion", "17",
						"cleanup.invert_equals=true",
						"public class Demo { static final StringBuilder LOG = new StringBuilder(); static String first() { LOG.append(\"1\"); return \"ab\"; } static String second() { LOG.append(\"2\"); return \"b\"; } @Override public boolean equals(Object other) { return other != null && other.getClass() == Demo.class && other.equals(this); } public static Object value() { LOG.setLength(0); boolean eq = first().equals(\"a\" + second()); return eq + \":\" + LOG; } }",
						"other.equals(this)", "true:12"),
				// #20: extract_increment preserves catch-block variable state on throwing expression
				Arguments.of("issue_20_extract_increment_catch_state", "17",
						"cleanup.extract_increment=true",
						"public class Demo { static int fail(int x) { throw new IllegalStateException(); } public static Object value() { int i = 0; try { fail(i++); } catch (IllegalStateException e) { return i; } return -1; } }",
						"fail(i++);", 1),
				// #21: controlflow_merge preserves NaN semantics and throwing % guard
				Arguments.of("issue_21_controlflow_merge_nan_and_mod", "17",
						"cleanup.controlflow_merge=true",
						"public class Demo { static String trace(double d, int a, int b) { StringBuilder sb = new StringBuilder(); if (d < 0.0) { sb.append(\"L\"); } else { sb.append(\"F\"); sb.append(\"L\"); } boolean threw = false; try { if (a % b == 0) { sb.append(\"X\"); } else { sb.append(\"X\"); } } catch (ArithmeticException e) { threw = true; } return sb + \":\" + threw; } public static Object value() { return trace(Double.NaN, 1, 0); } }",
						"!(d < 0.0)", "FL:true"),
				// #22: pull_out_if_from_if_else preserves outer division exception before inner false guard
				Arguments.of("issue_22_pull_out_if_exception_order", "17",
						"cleanup.pull_out_if_from_if_else=true",
						"public class Demo { static boolean f(int a, int b, boolean flag) { try { if (a / b > 0) { if (flag) { return true; } } else { if (flag) { return false; } } } catch (ArithmeticException e) { return true; } return false; } public static Object value() { return f(1, 0, false); } }",
						"if (a / b > 0)", true),
				// #23: break_loop preserves trailing-element ArrayIndexOutOfBoundsException and boxed null NPE
				Arguments.of("issue_23_break_loop_trailing_exceptions", "17",
						"cleanup.break_loop=true",
						"public class Demo { public static Object value() { byte[] a = {1, 2}; byte[] b = {9}; boolean oob = false; boolean mismatch = false; try { for (int i = 0; i < a.length; i++) { if (a[i] != b[i]) { mismatch = true; } } } catch (ArrayIndexOutOfBoundsException e) { oob = true; } Integer[] boxed = {5, null}; boolean npe = false; boolean found = false; try { for (int x : boxed) { if (x == 5) { found = true; } } } catch (NullPointerException e) { npe = true; } return mismatch + \":\" + oob + \":\" + found + \":\" + npe; } }",
						"mismatch = true;", "true:true:true:true"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("regressionSafetyCases")
	void regressionSafetyGuardsPreserveRuntimeSemanticsThroughOsgi(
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
		assertThat(after).as("%s safety fragment", name).contains(expectedFragment);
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
