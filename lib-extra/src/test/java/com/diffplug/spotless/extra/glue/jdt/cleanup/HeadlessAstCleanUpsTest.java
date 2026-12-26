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

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.internal.ui.fix.MapCleanUpOptions;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.junit.jupiter.api.Test;

/**
 * Fast, focused per-cleanup unit tests covering every branch, transformation, idempotency check,
 * and safety guard in {@link AstCleanUpSupport}, {@link ExpressionCleanUps},
 * {@link ControlFlowCleanUps}, and {@link ModernizationCleanUps}. End-to-end OSGi, {@code javac},
 * and runtime-execution tests live in {@code EclipseJdtAstCleanUpsIntegrationTest}.
 */
class HeadlessAstCleanUpsTest {

	private static String apply(ICleanUp cleanUp, Map<String, String> options, String source) {
		return apply(cleanUp, options, source, "17");
	}

	private static String apply(ICleanUp cleanUp, Map<String, String> options, String source, String javaVersion) {
		cleanUp.setOptions(new MapCleanUpOptions(options));
		return CleanUpApplier.apply(cleanUp, source, CleanUpConstants.compilerOptions(javaVersion),
				new CleanUpDiagnostics(true), new File("Demo.java"));
	}

	private static String applyIdempotent(ICleanUp cleanUp, Map<String, String> options, String source) {
		return applyIdempotent(cleanUp, options, source, "17");
	}

	private static String applyIdempotent(ICleanUp cleanUp, Map<String, String> options, String source, String javaVersion) {
		String after = apply(cleanUp, options, source, javaVersion);
		assertThat(after).isNotEqualTo(source);
		assertThat(apply(cleanUp, options, after, javaVersion)).isEqualTo(after);
		return after;
	}

	private static void assertUnchanged(ICleanUp cleanUp, Map<String, String> options, String source) {
		assertThat(apply(cleanUp, options, source)).isEqualTo(source);
	}

	// --- AstCleanUpSupport ---

	@Test
	void disabledCleanUpsRequireNoAstAndReturnNullFix() throws Exception {
		CompilationUnit ast = CleanUpApplier.parse("class Demo {}", CleanUpConstants.DEFAULT_COMPILER_OPTIONS, "Demo.java");
		CleanUpContext ctx = new CleanUpContext((ICompilationUnit) ast.getTypeRoot(), ast);
		ICleanUp cleanUp = ExpressionCleanUps.numberSuffix();
		cleanUp.setOptions(new MapCleanUpOptions(Map.of()));
		assertThat(cleanUp.getRequirements().requiresAST()).isFalse();
		assertThat(cleanUp.createFix(ctx)).isNull();

		// Enabled on unchanged code -> createChange returns null directly.
		cleanUp.setOptions(new MapCleanUpOptions(Map.of("cleanup.number_suffix", "true")));
		assertThat(cleanUp.createFix(ctx).createChange(null)).isNull();

		for (ICleanUp cu : List.of(ExpressionCleanUps.alwaysParentheses(), ExpressionCleanUps.neverParentheses())) {
			cu.setOptions(new MapCleanUpOptions(Map.of("cleanup.use_parentheses_in_expressions", "true")));
			assertThat(cu.getRequirements().requiresAST()).isFalse();
			assertThat(cu.createFix(ctx)).isNull();
			cu.setOptions(new MapCleanUpOptions(Map.of(
					"cleanup.always_use_parentheses_in_expressions", "true",
					"cleanup.never_use_parentheses_in_expressions", "true")));
			assertThat(cu.getRequirements().requiresAST()).isFalse();
			assertThat(cu.createFix(ctx)).isNull();
		}
	}

	@Test
	void addImportHandlesConflictsWildcardsStaticAndModuleImports() {
		Map<String, String> opts = Map.of("cleanup.objects_equals", "true");
		String conflict = "import com.custom.Objects;\nclass Demo { boolean f(String a, String b) { return a == null ? b == null : a.equals(b); } }\n";
		assertThat(applyIdempotent(ModernizationCleanUps.objectsEquals(), opts, conflict))
				.contains("return java.util.Objects.equals(a, b);")
				.doesNotContain("import java.util.Objects;");

		String withWildcard = "import static java.lang.Math.max;\nimport java.io.*;\nimport java.util.List;\nimport java.util.*;\n"
				+ "class Demo { boolean f(String a, String b) { return a == null ? b == null : a.equals(b); } }\n";
		assertThat(applyIdempotent(ModernizationCleanUps.objectsEquals(), opts, withWildcard))
				.contains("return Objects.equals(a, b);")
				.doesNotContain("import java.util.Objects;");

		String withStaticWildcard = "import static java.util.*;\nclass Demo { boolean f(String a, String b) { return a == null ? b == null : a.equals(b); } }\n";
		assertThat(applyIdempotent(ModernizationCleanUps.objectsEquals(), opts, withStaticWildcard))
				.containsOnlyOnce("import java.util.Objects;")
				.contains("return Objects.equals(a, b);");

		String withWildcardPrefix = "import com.custom.Objects.*;\nclass Demo { boolean f(String a, String b) { return a == null ? b == null : a.equals(b); } }\n";
		assertThat(applyIdempotent(ModernizationCleanUps.objectsEquals(), opts, withWildcardPrefix))
				.containsOnlyOnce("import java.util.Objects;")
				.contains("return Objects.equals(a, b);");

		String withModule = "import module java.util;\nclass Demo { boolean f(String a, String b) { return a == null ? b == null : a.equals(b); } }\n";
		assertThat(applyIdempotent(ModernizationCleanUps.objectsEquals(), opts, withModule, "25"))
				.containsOnlyOnce("import java.util.Objects;")
				.contains("return Objects.equals(a, b);");
	}

	// --- ExpressionCleanUps ---

	@Test
	void numberSuffixUppercasesLongSuffixes() {
		String out = applyIdempotent(ExpressionCleanUps.numberSuffix(), Map.of("cleanup.number_suffix", "true"),
				"class Demo { long a = 42l; long b = 0x1fl; long c = 7L; int d = 5; }");
		assertThat(out).isEqualTo("class Demo { long a = 42L; long b = 0x1fL; long c = 7L; int d = 5; }");
	}

	@Test
	void alwaysParenthesesWrapsNestedInfixAndTernaryConditions() {
		Map<String, String> opts = Map.of(
				"cleanup.use_parentheses_in_expressions", "true",
				"cleanup.always_use_parentheses_in_expressions", "true");
		String out = applyIdempotent(ExpressionCleanUps.alwaysParentheses(), opts,
				"class Demo { int f(Object o, boolean c, int a, int b) { boolean g = a + b * 2 > 5; int r = o instanceof String ? 1 : (c ? 2 : 3); int s = a == 1 ? 10 : 20; return (g ? 1 : 0) + r + s; } }");
		assertThat(out).contains("(a + (b * 2)) > 5")
				.contains("(o instanceof String) ? 1 : (c ? 2 : 3)")
				.contains("(a == 1) ? 10 : 20");
	}

	@Test
	void neverParenthesesRemovesRedundantButKeepsRequiredParentheses() {
		Map<String, String> opts = Map.of(
				"cleanup.use_parentheses_in_expressions", "true",
				"cleanup.never_use_parentheses_in_expressions", "true");
		String out = applyIdempotent(ExpressionCleanUps.neverParentheses(), opts,
				"class Demo { int f(int a, int b, int c, Object o) { int k = (1); int x = ((a * b) + c) + ((a + b) + c) + (a); return (x + k); } }");
		assertThat(out).isEqualTo(
				"class Demo { int f(int a, int b, int c, Object o) { int k = 1; int x = a * b + c + (a + b + c) + a; return x + k; } }");

		String needed = "class Demo { int f(int a, int b, int c, Object o, boolean flag) { int x = (a + b) * c; int y = a - (b - c); int z = ((a - b) - c) + (a + (b + c)) + ((a + b) - c); boolean n = !(flag && true); return ((String) o).length() + x + y + z + (n ? 1 : 0); } }";
		assertUnchanged(ExpressionCleanUps.neverParentheses(), opts, needed);
	}

	@Test
	void lazyLogicalOperatorRewritesPassiveBooleansAndPreservesSideEffects() {
		Map<String, String> opts = Map.of("cleanup.lazy_logical_operator", "true");
		String out = applyIdempotent(ExpressionCleanUps.lazyLogicalOperator(), opts, """
				class Demo {
					boolean f1, f2;
					boolean f(boolean a, boolean b, boolean c, int x, int y) {
						boolean r1 = (a & b & c) | (a | !b);
						boolean r2 = this.f1 & this.f2;
						boolean r3 = a & (x + y + 1 == 0);
						return r1 && r2 && r3;
					}
				}
				""");
		assertThat(out).contains("(a && b && c) || (a || !b)")
				.contains("this.f1 && this.f2")
				.contains("a && (x + y + 1 == 0)");

		assertUnchanged(ExpressionCleanUps.lazyLogicalOperator(), opts, """
				class Demo {
					boolean f1;
					Demo self() { return this; }
					boolean side() { return true; }
					int num() { return 1; }
					boolean f(boolean a, Boolean boxed, int x, int y) {
						int z = x & y;
						return (a & side()) | (a | (x / y > 0)) | (a & (x % y == 0))
							| (a & self().f1) | (a & boxed) | (boxed & a) | (a & (++x > 0)) | (a & !side())
							| (a & (side() ? true : false)) | (a & (x + num() == 0))
							| (a & (num() + x == 0)) | (a & (x + y + num() == 0))
							| (a & f1 & side()) | (a & f1 & boxed);
					}
				}
				""");
	}

	@Test
	void pushDownNegationAppliesDeMorganAndInvertsComparisonsSafely() {
		Map<String, String> opts = Map.of("cleanup.push_down_negation", "true");
		String out = applyIdempotent(ExpressionCleanUps.pushDownNegation(), opts, """
				class Demo {
					boolean f(boolean a, boolean b, boolean c, int x, int y, int z, double d, float f) {
						int n = -(-x);
						boolean r1 = !(a && !b && c);
						boolean r2 = !(a || b);
						boolean r3 = !(x < y);
						boolean r4 = !(x == y);
						boolean r5 = !(!a);
						boolean r6 = !(d == 1.0) && !(d != 2.0);
						boolean r7 = !(unknown == 1);
						boolean r8 = !((x < y) && (d < 1.0));
						boolean r9 = !(x == 1 && y == 2 && z == 3);
						boolean r10 = !((x == 1 && y == 2) && z == 3);
						return n == 0 && r1 && r2 && r3 && r4 && r5 && r6 && r7 && r8 && r9 && r10;
					}
				}
				""");
		assertThat(out).contains("int n = -(-x);")
				.contains("!a || b || !c")
				.contains("!a && !b")
				.contains("x >= y")
				.contains("x != y")
				.contains("boolean r5 = a;")
				.contains("(d != 1.0) && (d == 2.0)")
				.contains("unknown != 1")
				.contains("x >= y || !(d < 1.0)")
				.contains("boolean r9 = x != 1 || y != 2 || z != 3;")
				.contains("boolean r10 = x != 1 || y != 2 || z != 3;");

		assertUnchanged(ExpressionCleanUps.pushDownNegation(), opts,
				"class Demo { boolean f(boolean a, boolean b, double d, float f) { return !(d < 1) && !(1 < d) && !(f <= 2.0f) && !(unknown < 1) && !(1 < unknown) && !(a & b) && !a; } }");
	}

	@Test
	void strictlyEqualOrDifferentRewritesBooleanEquivalenceAndXor() {
		Map<String, String> opts = Map.of("cleanup.strictly_equal_or_different", "true");
		String out = applyIdempotent(ExpressionCleanUps.strictlyEqualOrDifferent(), opts,
				"class Demo { boolean f(boolean a, boolean b) { boolean eq1 = (a && b) || (!a && !b); boolean xor1 = (a && !b) || (!a && b); boolean xor2 = (a || b) && (!b || !a); boolean eq2 = (a || !b) && (!a || b); return eq1 && xor1 && xor2 && eq2; } }");
		assertThat(out).contains("boolean eq1 = a == b;")
				.contains("boolean xor1 = a ^ b;")
				.contains("boolean xor2 = a ^ b;")
				.contains("boolean eq2 = a == b;");

		assertUnchanged(ExpressionCleanUps.strictlyEqualOrDifferent(), opts, """
				class Demo {
					boolean side() { return true; }
					boolean f(boolean a, boolean b, boolean c, boolean d, boolean e, boolean g) {
						return ((a && b) || (!a && !b) || c)
							&& ((a && b) == (!a && !b))
							&& ((a && b && true) || (!a && !b))
							&& ((a && b) || c)
							&& ((a || b) || (c && d))
							&& ((a && b) || (c || d))
							&& ((a && b) || (c && d))
							&& ((a && b) || (c && a))
							&& ((a && b) || (a && c))
							&& ((a && b) || (a && !b))
							&& ((a && b) || (!a && b))
							&& ((side() && b) || (!side() && !b))
							&& ((a && side()) || (!a && !side()));
					}
				}
				""");
	}

	@Test
	void ternaryOperatorAndOperandFactorizationRewriteBooleanFormulas() {
		Map<String, String> ternOpts = Map.of("cleanup.ternary_operator", "true");
		String ternOut = applyIdempotent(ExpressionCleanUps.ternaryOperator(), ternOpts,
				"class Demo { boolean f(boolean c, boolean x, boolean y) { boolean r1 = (c && x) || (!c && y); boolean r2 = (!c && x) || (y && c); boolean r3 = (x && c) || (y && !c); return r1 && r2 && r3; } }");
		assertThat(ternOut).contains("boolean r1 = c ? x : y;")
				.contains("boolean r2 = c ? y : x;")
				.contains("boolean r3 = c ? x : y;");

		assertUnchanged(ExpressionCleanUps.ternaryOperator(), ternOpts, """
				class Demo {
					boolean side() { return true; }
					boolean f(boolean a, boolean b, boolean c, boolean d) {
						return ((a || b) && (c || d))
							&& ((a && b) || (c && d))
							&& ((a && b) || (a && c))
							&& ((side() && b) || (!side() && c));
					}
				}
				""");

		Map<String, String> factOpts = Map.of("cleanup.operand_factorization", "true");
		String factOut = applyIdempotent(ExpressionCleanUps.operandFactorization(), factOpts,
				"class Demo { boolean f(boolean a, boolean b, boolean c) { boolean r1 = (a && b) || (a && c); boolean r2 = (a || b) && (a || c); return r1 && r2; } }");
		assertThat(factOut).contains("boolean r1 = a && (b || c);").contains("boolean r2 = a || (b && c);");

		assertUnchanged(ExpressionCleanUps.operandFactorization(), factOpts, """
				class Demo {
					boolean side() { return true; }
					boolean f(boolean a, boolean b, boolean c, boolean d, int[] arr, int i) {
						return ((a && b) || (c && d))
							&& ((side() && b) || (side() && c))
							&& ((a && side()) || (a && c))
							&& ((a && b) || (a && side()))
							&& ((i < arr.length && arr[i++] == 0) || (i < arr.length && arr[i] == 1));
					}
				}
				""");
	}

	// --- ControlFlowCleanUps ---

	@Test
	void uselessReturnAndUselessContinueCleanUpTrailingJumps() {
		Map<String, String> retOpts = Map.of("cleanup.useless_return", "true");
		String retOut = applyIdempotent(ControlFlowCleanUps.uselessReturn(), retOpts,
				"class Demo { Demo() { return; } void noop() { Runnable r = () -> { return; }; r.run(); return; } }");
		assertThat(retOut).doesNotContain("return;");
		assertUnchanged(ControlFlowCleanUps.uselessReturn(), retOpts,
				"class Demo { void empty() {} int val() { return 1; } void early(boolean c) { if (c) { return; } int x = 1; } }");

		Map<String, String> contOpts = Map.of("cleanup.useless_continue", "true");
		String contOut = applyIdempotent(ControlFlowCleanUps.uselessContinue(), contOpts,
				"class Demo { void f() { int s = 0; for (int i = 0; i < 3; i++) { s += i; continue; } for (int x : new int[]{1}) { s += x; continue; } while (s < 5) { s++; continue; } do { s++; continue; } while (s < 6); } }");
		assertThat(contOut).doesNotContain("continue;");
		assertUnchanged(ControlFlowCleanUps.uselessContinue(), contOpts, """
				class Demo {
					void f(boolean c) {
						int x = 0;
						for (int i = 0; i < 1; i++) x++;
						while (c) {}
						while (c) { x++; }
						outer: for (int i = 0; i < 1; i++) { for (int j = 0; j < 1; j++) { continue outer; } }
					}
				}
				""");
	}

	@Test
	void unloopedWhileAndUnreachableBlockSimplifyControlFlow() {
		Map<String, String> whileOpts = Map.of("cleanup.unlooped_while", "true");
		String whileOut = applyIdempotent(ControlFlowCleanUps.unloopedWhile(), whileOpts,
				"class Demo { int f(int x) { while (x > 0) { for (int i = 0; i < 1; i++) { if (i == 0) continue; break; } x += 5; break; } return x; } }");
		assertThat(whileOut).contains("if (x > 0)").contains("x += 5;").containsOnlyOnce("break;");

		assertUnchanged(ControlFlowCleanUps.unloopedWhile(), whileOpts, """
				class Demo {
					void f(boolean c, boolean x) {
						int n = 0;
						while (c) n++;
						while (c) {}
						while (c) { n++; }
						while (c) { for (int i = 0; i < 1; i++) {} if (x) continue; break; }
						while (c) { for (int i = 0; i < 1; i++) {} if (x) break; n++; break; }
						outer1: while (c) { break outer1; }
						outer2: while (c) { for (int i = 0; i < 1; i++) { if (x) continue outer2; } break; }
						outer3: while (c) { for (int i = 0; i < 1; i++) { if (x) break outer3; } break; }
					}
				}
				""");

		Map<String, String> unreachOpts = Map.of("cleanup.unreachable_block", "true");
		String unreachOut = applyIdempotent(ControlFlowCleanUps.unreachableBlock(), unreachOpts,
				"class Demo { int f() { int x = 0; if (true) { x += 1; } else { x += 100; } if (false) { x += 100; } else { x += 2; } if (false) { x += 100; } return x; } }");
		assertThat(unreachOut).doesNotContain("100").contains("x += 1;").contains("x += 2;");
		assertUnchanged(ControlFlowCleanUps.unreachableBlock(), unreachOpts,
				"class Demo { void f(boolean a) { if (a) if (false) f(false); } }");
	}

	@Test
	void reduceIndentationMergeConditionalBlocksAndPullUpAssignment() {
		Map<String, String> indOpts = Map.of("cleanup.reduce_indentation", "true");
		String indOut = applyIdempotent(ControlFlowCleanUps.reduceIndentation(), indOpts, """
				class Demo {
					int f(boolean a, boolean b) {
						if (a) { return 1; } else { f(false, false); }
						if (a) { return 2; } else { int y = 3; f(false, false); }
						int z = 4;
						if (b) return 5; else return z;
					}
				}
				""");
		assertThat(indOut).doesNotContain("else").contains("int y = 3;").contains("return z;");

		assertUnchanged(ControlFlowCleanUps.reduceIndentation(), indOpts, """
				class Demo {
					int f(boolean a, boolean b) {
						if (a) if (b) { return 1; } else { f(false, false); }
						if (a) {} else { f(false, false); }
						if (a) f(false, false); else { f(false, false); }
						if (a) { f(false, false); } else { f(false, false); }
						if (a) { return 1; } else { int x = 2; f(false, false); }
						int x = 3;
						return x;
					}
				}
				""");

		Map<String, String> mergeOpts = Map.of("cleanup.merge_conditional_blocks", "true");
		String mergeOut = applyIdempotent(ControlFlowCleanUps.mergeConditionalBlocks(), mergeOpts,
				"class Demo { int f(int x, boolean a, boolean b, boolean c, boolean d) { if (x == 1) { return 9; } else if (x == 2) { return 9; } else { return 0; } } int g(boolean a, boolean b, boolean c, boolean d) { if (a ? b : c) { return 7; } else if (d) { return 7; } if (a && b) { return 2; } else if (c) { return 2; } if ((a && b)) { return 3; } else if (c & d) { return 3; } if (a) { if (b) { return 1; } else if (c) { return 1; } } return 0; } }");
		assertThat(mergeOut).contains("x == 1 || x == 2")
				.contains("else { return 0; }")
				.contains("(a ? b : c) || d")
				.contains("(a && b) || c")
				.contains("(a && b) || (c & d)")
				.doesNotContain("((a && b))")
				.contains("if (b || c)");
		// Single-pass merge with nested mergeable if exercises returning false from visit().
		String singlePass = apply(ControlFlowCleanUps.mergeConditionalBlocks(), mergeOpts,
				"class Demo { int f(boolean a, boolean b, boolean c, boolean d) { if (a) { if (b) { return 1; } else if (c) { return 1; } } else if (d) { if (b) { return 1; } else if (c) { return 1; } } return 0; } }");
		assertThat(singlePass).contains("if (a || d)").contains("else if (c)");
		assertUnchanged(ControlFlowCleanUps.mergeConditionalBlocks(), mergeOpts, """
				class Demo {
					static String s = "fallback";
					void use(String v) {}
					int f(boolean a, boolean b, Object x, Object y) {
						if (a) { return 1; } else if (b) { return 2; }
						if (x instanceof String s) { use(s); } else if (a) { use(s); }
						if (a) { use(s); } else if (x instanceof String s) { use(s); }
						return 0;
					}
				}
				""");

		Map<String, String> pullOpts = Map.of("cleanup.pull_up_assignment", "true");
		String pullOut = applyIdempotent(ControlFlowCleanUps.pullUpAssignment(), pullOpts,
				"class Demo { static int c() { return 5; } int f() { int x = 0; boolean flag = false; if ((x = c()) > 3) { if (flag = true) { return x; } } return 0; } }");
		assertThat(pullOut).contains("x = c();").contains("if (x > 3)").contains("flag = true;").contains("if (flag)");
		assertUnchanged(ControlFlowCleanUps.pullUpAssignment(), pullOpts,
				"class Demo { static volatile int shared; int x; void f(boolean a) { int y = 0; if (a) if (a = false) f(a); if ((y += 1) > 0) {} if ((this.x = 1) > 0) {} if ((shared = 1) > 0) {} if ((unknownField = 1) > 0) {} if (y > 0) {} } }");
	}

	// --- ModernizationCleanUps ---

	@Test
	void useStringIsBlankAndMapCleanUps() {
		Map<String, String> blankOpts = Map.of("cleanup.use_string_is_blank", "true");
		String blankOut = applyIdempotent(ModernizationCleanUps.useStringIsBlank(), blankOpts,
				"class Demo { boolean f(String a, String b, String c) { return a.strip().isEmpty() || b.stripLeading().isEmpty() || c.stripTrailing().isEmpty(); } }", "11");
		assertThat(blankOut).contains("a.isBlank() || b.isBlank() || c.isBlank()");
		assertUnchanged(ModernizationCleanUps.useStringIsBlank(), blankOpts,
				"class Demo { String strip() { return \"\"; } boolean f(String s, StringBuilder sb) { return s.trim().isEmpty() || s.isEmpty() || s.toLowerCase().isEmpty() || strip().isEmpty() || unknown.strip().isEmpty() || sb.toString().isEmpty() || s.strip(1).isEmpty() || s.isEmpty(1); } }");

		Map<String, String> mapOpts = Map.of("cleanup.use_directly_map_method", "true");
		String mapOut = applyIdempotent(ModernizationCleanUps.useDirectlyMapMethod(), mapOpts, """
				import java.util.HashMap;
				class MyMap extends HashMap<String, Integer> {}
				class Demo {
					void f(MyMap m) {
						int sz = m.keySet().size();
						boolean e = m.values().isEmpty();
						boolean hk = m.keySet().contains("a");
						boolean hv = m.values().contains(2);
						m.keySet().remove("b");
						m.entrySet().clear();
					}
				}
				""");
		assertThat(mapOut).contains("m.size()").contains("m.isEmpty()").contains("m.containsKey(\"a\")")
				.contains("m.containsValue(2)").contains("m.remove(\"b\")").contains("m.clear()");
		assertUnchanged(ModernizationCleanUps.useDirectlyMapMethod(), mapOpts, """
				import java.util.List;
				import java.util.Map;
				import java.util.Set;
				class Demo {
					Set<String> keySet() { return Set.of(); }
					boolean f(Map<String, Integer> m, List<String> list) {
						int b = keySet().size();
						int c = list.subList(0, 1).size();
						m.keySet(1).size();
						m.keySet().iterator();
						m.clone().isEmpty();
						m.keySet().add("x");
						m.entrySet().remove("x");
						m.values().remove(1);
						m.keySet().containsAll(list);
						m.keySet().contains("a", "b");
						return m.keySet().remove("k");
					}
				}
				""");

		Map<String, String> cloneOpts = Map.of("cleanup.map_cloning", "true");
		String cloneOut = applyIdempotent(ModernizationCleanUps.mapCloning(), cloneOpts,
				"import java.util.HashMap; import java.util.Map; import java.util.SortedMap; import java.util.TreeMap; class Demo { Map<String, Integer> f(Map<String, Integer> src, SortedMap<String, Integer> sorted) { Map<String, Integer> copy = new HashMap<>(); copy.putAll(src); Map<String, Integer> fromSorted = new HashMap<>(); fromSorted.putAll(sorted); Map<String, Integer> tree = new TreeMap<>(); tree.putAll(src); return tree; } }");
		assertThat(cloneOut).contains("new HashMap<>(src)").contains("new HashMap<>(sorted)").contains("new TreeMap<>(src)").doesNotContain("putAll");
		assertUnchanged(ModernizationCleanUps.mapCloning(), cloneOpts, """
				import java.util.ArrayList;
				import java.util.HashMap;
				import java.util.List;
				import java.util.Map;
				import java.util.SortedMap;
				import java.util.TreeMap;
				class Demo {
					static class CustomMap extends HashMap<String, String> {}
					void f(Map<String, String> src, Map<String, String> other, SortedMap<String, String> sorted) {
						int x = 1;
						Map<String, String> tm = new TreeMap<>(); tm.putAll(sorted);
						Map<String, String> m1 = new HashMap<>(), m2 = new HashMap<>(); m1.putAll(src);
						Map<String, String> a = null; a.putAll(src);
						Map<String, String> b = new HashMap<>(16); b.putAll(src);
						Map<String, String> c = new HashMap<>() {}; c.putAll(src);
						CustomMap cm = new CustomMap(); cm.putAll(src);
						Object d = new UnknownMap<>(); d.putAll(src);
						List<String> e = new ArrayList<>(); e.putAll(src);
						Map<String, String> g = new HashMap<>();
						int sep = 0;
						Map<String, String> h = new HashMap<>();
						h.clear();
						Map<String, String> k = new HashMap<>();
						other.putAll(src);
						Map<String, String> l = new HashMap<>();
						l.putAll("notAMap");
						Map<String, String> last = new HashMap<>();
					}
				}
				""");
	}

	@Test
	void primitiveParsingSerializationAndUnboxingCleanUps() {
		Map<String, String> parseOpts = Map.of("cleanup.primitive_parsing", "true");
		String parseOut = applyIdempotent(ModernizationCleanUps.primitiveParsing(), parseOpts,
				"class Demo { long f() { int a = Integer.valueOf(\"42\").intValue(); int b = Integer.valueOf(\"ff\", 16).intValue(); long c = new Long(\"10\").longValue(); boolean d = Boolean.valueOf(\"true\").booleanValue(); return a + b + c + (d ? 1 : 0); } }");
		assertThat(parseOut).contains("Integer.parseInt(\"42\")").contains("Integer.parseInt(\"ff\", 16)")
				.contains("Long.parseLong(\"10\")").contains("Boolean.parseBoolean(\"true\")");

		Map<String, String> serOpts = Map.of("cleanup.primitive_serialization", "true");
		String serOut = applyIdempotent(ModernizationCleanUps.primitiveSerialization(), serOpts,
				"class Demo { String f(int x, char ch) { return Integer.valueOf(x).toString() + new Character(ch).toString(); } }");
		assertThat(serOut).contains("Integer.toString(x) + Character.toString(ch)");

		String primNeg = """
				class Demo {
					int intValue() { return 0; }
					void f(Integer a, Character ch) {
						int r1 = Integer.valueOf("1").intValue(1);
						char r2 = new Character("a").charValue();
						long r3 = Integer.valueOf("1").longValue();
						int r4 = intValue();
						int r5 = unknown.intValue();
						int r6 = a.intValue();
						int r7 = new Integer().intValue();
						int r8 = Integer.valueOf(42).intValue();
						int r9 = Integer.decode("1").intValue();
						String s1 = Integer.valueOf(1).toString(1);
						String s2 = a.toString();
						String s3 = Integer.valueOf(1, 2).toString();
						String s4 = Integer.valueOf("1").toString();
					}
				}
				""";
		assertUnchanged(ModernizationCleanUps.primitiveParsing(), parseOpts, primNeg);
		assertUnchanged(ModernizationCleanUps.primitiveSerialization(), serOpts, primNeg);

		Map<String, String> unboxOpts = Map.of("cleanup.use_unboxing", "true");
		String unboxOut = applyIdempotent(ModernizationCleanUps.useUnboxing(), unboxOpts, """
				class Demo {
					int ret(Integer n, boolean c) { if (c) { return n.intValue(); } return 0; }
					int f(Integer a, Integer other, Boolean flag) {
						int b = a.intValue();
						int c;
						c = a.intValue();
						int s1 = a.intValue() + 1;
						int s2 = 1 + a.intValue();
						int s3 = a.intValue() + other.intValue();
						boolean eqLit = a.intValue() == 1 && a.intValue() != 2 && 1 == a.intValue();
						for (int idx = a.intValue(); idx < 1; idx++) {}
						while (flag.booleanValue()) { break; }
						if (flag.booleanValue() && eqLit) { return !Boolean.FALSE.booleanValue() ? b + c + s1 + s2 + s3 : 0; }
						return ret(a, true);
					}
				}
				""");
		assertThat(unboxOut).contains("return n;").contains("int b = a;").contains("c = a;")
				.contains("a + 1").contains("1 + a").contains("a + other")
				.contains("a == 1 && a != 2 && 1 == a")
				.contains("for (int idx = a;")
				.contains("while (flag)").contains("if (flag && eqLit)").contains("!Boolean.FALSE ?");

		assertUnchanged(ModernizationCleanUps.useUnboxing(), unboxOpts, """
				import java.util.function.Supplier;
				class Demo {
					void g(int x) {}
					void g(Object x) {}
					void consume(boolean b) {}
					Integer boxedRet(Integer a) { return a.intValue(); }
					long wrongPrimRet(Integer a) { return a.intValue(); }
					int lambdaInsideIntMethod(Integer a) { Supplier<Integer> sup = () -> { return a.intValue(); }; return 0; }
					{ return Integer.valueOf(1).intValue(); }
					boolean f(Integer a, Integer b, Long l, Boolean flag) {
						g(a.intValue());
						var v = a.intValue();
						for (var idx = a.intValue(); idx < 1; idx++) {}
						Object o = a.intValue();
						Object o2; o2 = a.intValue();
						int x = a.intValue(1);
						int h = a.hashCode();
						int len = "".length();
						int boxedLeft = b + a.intValue();
						long y = a.longValue();
						int w = a.intValue() + 1 + 2;
						int u = a.intValue() + unknown;
						int neg = -a.intValue();
						consume(flag.booleanValue());
						flag.booleanValue();
						boolean eq2 = b == a.intValue();
						boolean eqBoth = a.intValue() == b.intValue();
						boolean neBoth = a.intValue() != b.intValue();
						boolean eqCross = a.intValue() == l.longValue();
						return (a.intValue() == b) && eq2 && eqBoth && neBoth && eqCross && v == 0;
					}
				}
				""");
	}

	@Test
	void objectsEqualsCleanUp() {
		Map<String, String> eqOpts = Map.of("cleanup.objects_equals", "true");
		String eqOut = applyIdempotent(ModernizationCleanUps.objectsEquals(), eqOpts, """
				class Demo {
					final String a;
					Demo(String a) { this.a = a; }
					public boolean equals(Object o) {
						if (!(o instanceof Demo other)) return false;
						if (a == null) { if (other.a != null) return false; } else if (!a.equals(other.a)) return false;
						return true;
					}
					boolean exprs(String x, String y) {
						boolean e1 = (x == y) || (x != null && x.equals(y));
						boolean e2 = (x == y) || (y != null && y.equals(x));
						boolean e3 = (x == y) || (null != x && x.equals(y));
						boolean e4 = x == null ? y == null : x.equals(y);
						return e1 && e2 && e3 && e4;
					}
				}
				""");
		assertThat(eqOut).containsOnlyOnce("import java.util.Objects;")
				.containsPattern("if \\(!Objects\\.equals\\(a, other\\.a\\)\\) \\{\\s*return false;\\s*\\}")
				.contains("boolean e1 = Objects.equals(x, y);")
				.contains("boolean e2 = Objects.equals(x, y);")
				.contains("boolean e3 = Objects.equals(x, y);")
				.contains("boolean e4 = Objects.equals(x, y);");

		assertUnchanged(ModernizationCleanUps.objectsEquals(), eqOpts, """
				class Demo {
					String side() { return ""; }
					boolean eqNeg(String a, String b, String c, boolean flag) {
						boolean n1 = (a == b) || (c != null && c.equals(b));
						boolean n1b = (a == b) || (c != null && c.equals(a));
						boolean n2 = (a == b) || (a != null && a.equals(c));
						boolean n3 = (a == b) || (a != c && a.equals(b));
						boolean n4 = (side() == b) || (side() != null && side().equals(b));
						boolean n5 = (a == side()) || (a != null && a.equals(side()));
						boolean n6 = (a == b) || (a != null && equals(b));
						boolean n7 = (a == b) || (a != null && c.equals(b));
						boolean n8 = (a == b) || (a != null && a.compareTo(b) == 0);
						boolean n9 = (a != b) || (a != null && a.equals(b));
						boolean n10 = (a == b) || (a != null || a.equals(b));
						boolean c0 = a != null ? b == null : a.equals(b);
						boolean c0b = a == b ? b == null : a.equals(b);
						boolean c1 = a == null ? b == null : a.equals(c);
						boolean c2 = a == null ? b != null : a.equals(b);
						boolean c3 = side() == null ? b == null : side().equals(b);
						boolean c4 = a == null ? side() == null : a.equals(side());
						if (a != null) { if (b != null) return false; } else if (!a.equals(b)) return false;
						if (a == null) {} else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return false; } else if (!a.equals(b)) return false; else return true;
						if (a == null) { side(); } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return false; else return true; } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return true; } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return flag; } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) side(); } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return false; } else if (!a.equals(b)) return true;
						if (a == null) { if (b == null) return false; } else if (!a.equals(b)) return false;
						if (a == null) { if (b != null) return false; } else if (a.equals(b)) return false;
						if (side() == null) { if (b != null) return false; } else if (!side().equals(b)) return false;
						if (a == null) { if (side() != null) return false; } else if (!a.equals(side())) return false;
						if (a == null) { if (b != null) return false; } else if (!a.equals(c)) return false;
						return n1 && n1b && n2 && n3 && n4 && n5 && n6 && n7 && n8 && n9 && n10 && c0 && c0b && c1 && c2 && c3 && c4;
					}
				}
				""");
	}

	@Test
	void objectsHashCleanUp() {
		Map<String, String> hashOpts = Map.of("cleanup.hash", "true");
		String hashOut = applyIdempotent(ModernizationCleanUps.objectsHash(), hashOpts, """
				import java.util.Objects;
				class Demo {
					String name; int count; boolean active; float ratio;
					@Override public int hashCode() {
						final int prime = 31;
						int result = 1;
						result = prime * result + ((name == null) ? 0 : name.hashCode());
						result = prime * result + Integer.hashCode(this.count);
						result = prime * result + (active ? 1231 : 1237);
						result = prime * result + Float.floatToIntBits(ratio);
						return result;
					}
				}
				class OneField {
					String a; int b;
					@Override public int hashCode() {
						final int prime = 31;
						int result = 1;
						result = prime * result + Objects.hashCode(a);
						result = prime * result + this.b;
						return result;
					}
				}
				class SingleField {
					int plain;
					@Override public int hashCode() {
						final int prime = 31;
						int result = 1;
						result = prime * result + plain;
						return result;
					}
				}
				""");
		assertThat(hashOut).containsOnlyOnce("import java.util.Objects;")
				.contains("return Objects.hash(name, this.count, active, ratio);")
				.contains("return Objects.hash(a, this.b);")
				.contains("return Objects.hash(plain);");

		assertUnchanged(ModernizationCleanUps.objectsHash(), hashOpts, """
				import java.util.Arrays;
				import java.util.Objects;
				abstract class H0 { int a; public abstract int hashCode(); public int other() { int p = 31; int r = 1; r = p * r + a; return r; } public int hashCode(int x) { int p = 31; int r = 1; r = p * r + a; return r; } }
				class H1 { public int hashCode() { int p = 31; int r = 1; return r; } }
				class H2 { int a; public int hashCode() { int p = 17; int r = 1; r = p * r + a; return r; } }
				class H3 { int a; public int hashCode() { int p = 31; int r = 0; r = p * r + a; return r; } }
				class H4 { int a; public int hashCode() { int p = 31; int r = 1; r = p * r + a; int x = 0; } }
				class H5 { int a; public int hashCode() { int p = 31; int r = 1; r = p * r + a; return 0; } }
				class H7 { public int hashCode() { int p = 31; int r = 1; int x = 0; return r; } }
				class H8 { void g() {} public int hashCode() { int p = 31; int r = 1; g(); return r; } }
				class H9 { int a; public int hashCode() { int p = 31; int r = 1; r += p * r + a; return r; } }
				class H10 { int a, o; public int hashCode() { int p = 31; int r = 1; o = p * r + a; return r; } }
				class H11 { public int hashCode() { int p = 31; int r = 1; r = p * r; return r; } }
				class H12 { int a; public int hashCode() { int p = 31; int r = 1; r = r + a; return r; } }
				class H13 { int a; public int hashCode() { int p = 31; int r = 1; r = 31 * r + a; return r; } }
				class H14 { int a, o; public int hashCode() { int p = 31; int r = 1; r = p * o + a; return r; } }
				class H15 { String s; public int hashCode() { int p = 31; int r = 1; r = p * r + (s == null ? 1 : s.hashCode()); return r; } }
				class H16 { String s; public int hashCode() { int p = 31; int r = 1; r = p * r + (s == null ? 0 : hashCode()); return r; } }
				class H17 { String s, t; public int hashCode() { int p = 31; int r = 1; r = p * r + (s == null ? 0 : t.hashCode()); return r; } }
				class H18 { String s; public int hashCode() { int p = 31; int r = 1; r = p * r + (s == null ? 0 : s.length()); return r; } }
				class H19 { boolean b; public int hashCode() { int p = 31; int r = 1; r = p * r + (b ? 1231 : 0); return r; } }
				class H20 { boolean b; public int hashCode() { int p = 31; int r = 1; r = p * r + (b ? 0 : 1237); return r; } }
				class H21 { double d; public int hashCode() { int p = 31; int r = 1; r = p * r + Double.doubleToLongBits(d); return r; } }
				class H22 { int a, b; public int hashCode() { int p = 31; int r = 1; r = p * r + Math.max(a, b); return r; } }
				class H23 { public int hashCode() { int p = 31; int r = 1; r = p * r + 123; return r; } }
				class H24 { int a; void g() {} public int hashCode() { g(); int r = 1; r = 31 * r + a; return r; } }
				class H25 { int a, x; public int hashCode() { int p = x; int r = 1; r = p * r + a; return r; } }
				class H26 { byte[] bytes; public int hashCode() { int p = 31; int r = 1; r = p * r + Arrays.hashCode(bytes); return r; } }
				class H27 { Object[] items; public int hashCode() { int p = 31; int r = 1; r = p * r + Objects.hashCode(items); return r; } }
				class H28 { int a; static int hashCode(int x) { return x; } public int hashCode() { int p = 31; int r = 1; r = p * r + hashCode(a); return r; } }
				class H29 { byte[] bytes; public int hashCode() { int p = 31; int r = 1; r = p * r + (bytes == null ? 0 : bytes.hashCode()); return r; } }
				class H30 { int a; static class Custom { static int hashCode(int x) { return x; } } public int hashCode() { int p = 31; int r = 1; r = p * r + Custom.hashCode(a); return r; } }
				class H31 { int a, b; public int hashCode() { int p = 31; int r = 1; r = p * r + Objects.hash(a, b); return r; } }
				class H32 { public int hashCode() { int p = 31; int r = 1; r = p * r + unknownField; return r; } }
				class H33 { int a; int calc() { return a; } public int hashCode() { int p = 31; int r = 1; r = p * r + calc(); return r; } }
				class H34 { public int hashCode() { int p = 31; int r = 1; r = p * r + Objects.hash(); return r; } }
				""");
	}

	@Test
	void instanceofKeywordCleanUp() {
		Map<String, String> instOpts = Map.of("cleanup.instanceof_keyword", "true");
		String instOut = applyIdempotent(ModernizationCleanUps.instanceofKeyword(), instOpts,
				"class Demo { boolean f(Object o) { return String.class.isInstance(o) && !Integer.class.isInstance(o); } }");
		assertThat(instOut).contains("(o instanceof String) && !(o instanceof Integer)");
		assertUnchanged(ModernizationCleanUps.instanceofKeyword(), instOpts,
				"class Demo { boolean f(Object o, Class<?> c) { return int.class.isInstance(o) || c.isInstance(o) || String.class.getName().isEmpty(); } }");
	}

	@Test
	void stringJoinCleanUp() {
		Map<String, String> joinOpts = Map.of("cleanup.join", "true");
		String joinOut = applyIdempotent(ModernizationCleanUps.stringJoin(), joinOpts, """
				import java.util.List;
				class Demo {
					String f(List<String> list, String[] arr) {
						StringBuilder sb1 = new StringBuilder();
						boolean first1 = true;
						for (String s : list) { if (first1) { first1 = false; } else { sb1.append(","); } sb1.append(s); }
						String r1 = sb1.toString();
						StringBuilder sb2 = new StringBuilder();
						boolean first2 = true;
						for (String s : arr) { if (!first2) sb2.append("-"); first2 = false; sb2.append(s); }
						String r2 = sb2.toString();
						StringBuilder sb3 = new StringBuilder();
						for (int i = 0; i < arr.length; i++) { if (i > 0) sb3.append(";"); sb3.append(arr[i]); }
						String r3 = sb3.toString();
						StringBuilder sb4 = new StringBuilder();
						for (int i = 0; i < list.size(); ++i) { if (i != 0) sb4.append(":"); sb4.append(list.get(i)); }
						return r1 + r2 + r3 + sb4.toString();
					}
				}
				""");
		assertThat(joinOut).contains("String.join(\",\", list)")
				.contains("String.join(\"-\", arr)")
				.contains("String.join(\";\", arr)")
				.contains("String.join(\":\", list)")
				.doesNotContain("StringBuilder")
				.doesNotContain("first1")
				.doesNotContain("first2")
				.doesNotContain("for (");
		assertUnchanged(ModernizationCleanUps.stringJoin(), joinOpts, """
				import java.util.List;
				class Demo {
					static class Box { int count; }
					int size() { return 0; }
					String get(int i) { return ""; }
					void noop() {}
					void twoStmts() {
						StringBuilder sb = new StringBuilder();
						sb.append("x");
					}
					void threeStmts(List<String> list) {
						StringBuilder sb = new StringBuilder();
						boolean first = true;
						for (String s : list) { if (first) first = false; else sb.append(","); sb.append(s); }
					}
					void f(List<String> list, List<String> list2, String[] arr, String[] arr2, String delim, List raw, List<Integer> ints, String[][] mat, int[] primArr, String notIter, StringBuilder other, Box box, boolean otherFlag) {
						int k = 0;
						// sb.length() > 0 / !sb.isEmpty() diverge on leading empty strings -> preserved
						StringBuilder l1 = new StringBuilder(); for (String s : list) { if (l1.length() > 0) l1.append(","); l1.append(s); } String rl1 = l1.toString();
						StringBuilder l2 = new StringBuilder(); for (String s : arr) { if (!l2.isEmpty()) l2.append(","); l2.append(s); } String rl2 = l2.toString();
						// Non-literal delimiter may be null -> preserved
						StringBuilder l3 = new StringBuilder(); boolean f3 = true; for (String s : list) { if (f3) f3 = false; else l3.append(delim); l3.append(s); } String rl3 = l3.toString();
						// StringBuffer & non-empty StringBuilder constructor
						StringBuffer sbuf = new StringBuffer(); boolean fsb = true; for (String s : list) { if (fsb) fsb = false; else sbuf.append(","); sbuf.append(s); } String rsbuf = sbuf.toString();
						StringBuilder b1 = new StringBuilder(10); boolean fb1 = true; for (String s : list) { if (fb1) fb1 = false; else b1.append(","); b1.append(s); } String rb1 = b1.toString();
						// First-flag negative branches
						StringBuilder b2 = new StringBuilder(); boolean fb2 = false; for (String s : list) { if (fb2) fb2 = false; else b2.append(","); b2.append(s); } String rb2 = b2.toString();
						StringBuilder b3 = new StringBuilder(); boolean fb3 = true; for (String s : list) { if (fb3) fb3 = false; else b3.append(","); b3.append(s); } String rb3 = b3.toString() + fb3;
						StringBuilder b4 = new StringBuilder(); boolean fb4 = true; for (String s : list) { if (fb4) fb4 = true; else b4.append(","); b4.append(s); } String rb4 = b4.toString();
						StringBuilder b5 = new StringBuilder(); boolean fb5 = true; for (String s : list) { if (fb5) fb5 = false; b5.append(s); } String rb5 = b5.toString();
						StringBuilder b6 = new StringBuilder(); boolean fb6 = true; for (String s : list) { if (!fb6) b6.append(","); else b6.append("x"); fb6 = false; b6.append(s); } String rb6 = b6.toString();
						StringBuilder b7 = new StringBuilder(); boolean fb7 = true; for (String s : list) { if (fb7) fb7 = false; else b7.append(","); b7.append("x"); } String rb7 = b7.toString();
						StringBuilder b8 = new StringBuilder(); boolean fb8 = true; int notLoop = 0; String rb8 = b8.toString();
						StringBuilder b9 = new StringBuilder(); boolean fb9 = true; for (String s : list) b9.append(s); String rb9 = b9.toString();
						StringBuilder b10 = new StringBuilder(); boolean fb10 = true; for (String s : list) { b10.append(","); b10.append(s); } String rb10 = b10.toString();
						StringBuilder b11 = new StringBuilder(); boolean fb11 = true; for (String s : list) { if (otherFlag) fb11 = false; else b11.append(","); b11.append(s); } String rb11 = b11.toString();
						StringBuilder b12 = new StringBuilder(); boolean fb12 = true; for (String s : list) { if (!otherFlag) b12.append(","); fb12 = false; b12.append(s); } String rb12 = b12.toString();
						StringBuilder b13 = new StringBuilder(); boolean fb13 = true; for (String s : list) { if (!fb13) b13.append(","); fb13 = true; b13.append(s); } String rb13 = b13.toString();
						StringBuilder b14 = new StringBuilder(); boolean fb14 = true; for (String s : list) { if (!fb14) b14.append(","); fb14 = false; other.append(s); } String rb14 = b14.toString();
						StringBuilder b15 = new StringBuilder(); boolean fb15 = true; for (String s : list) { b15.append(","); fb15 = false; b15.append(s); } String rb15 = b15.toString();
						StringBuilder b16 = new StringBuilder(); boolean fb16 = true; for (String s : list) { if (fb16) { fb16 |= false; } else b16.append(","); b16.append(s); } String rb16 = b16.toString();
						StringBuilder b17 = new StringBuilder(); boolean fb17 = true; for (String s : list) { if (fb17) { otherFlag = false; } else b17.append(","); b17.append(s); } String rb17 = b17.toString();
						StringBuilder b18 = new StringBuilder(); boolean fb18 = true; for (String s : list) { if (fb18) { fb18 = otherFlag; } else b18.append(","); b18.append(s); } String rb18 = b18.toString();
						StringBuilder b19 = new StringBuilder(); boolean fb19 = true; for (String s : list) { if (fb19) { noop(); } else b19.append(","); b19.append(s); } String rb19 = b19.toString();
						StringBuilder b20 = new StringBuilder(); boolean fb20 = true; for (String s : list) { if (fb20) fb20 = false; else { if (otherFlag) {} } b20.append(s); } String rb20 = b20.toString();
						StringBuilder b21 = new StringBuilder(); boolean fb21a = true, fb21b = true; for (String s : list) { if (fb21a) fb21a = false; else b21.append(","); b21.append(s); } String rb21 = b21.toString();
						StringBuilder b22 = new StringBuilder(); boolean fb22 = true; for (String s : list) { if (fb22) fb22 = false; else b22.append(","); b22.append(s); noop(); } String rb22 = b22.toString();
						StringBuilder b23 = new StringBuilder(); boolean fb23 = true; for (String s : list) { if (!fb23) b23.append(","); fb23 = false; b23.append(s); noop(); } String rb23 = b23.toString();
						// Indexed loop negative branches
						StringBuilder i1 = new StringBuilder(); for (int i = 1; i < arr.length; i++) { if (i > 0) i1.append(","); i1.append(arr[i]); } String ri1 = i1.toString();
						StringBuilder i2 = new StringBuilder(); for (int i = 0; i <= arr.length; i++) { if (i > 0) i2.append(","); i2.append(arr[i]); } String ri2 = i2.toString();
						StringBuilder i3 = new StringBuilder(); for (int i = 0; i < arr.length; i += 2) { if (i > 0) i3.append(","); i3.append(arr[i]); } String ri3 = i3.toString();
						StringBuilder i4 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 1) i4.append(","); i4.append(arr[i]); } String ri4 = i4.toString();
						StringBuilder i5 = new StringBuilder(); for (int i = 0; i < list.size(); i++) { if (i > 0) i5.append(","); i5.append(arr[i]); } String ri5 = i5.toString();
						StringBuilder i6 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) other.append(","); i6.append(arr[i]); } String ri6 = i6.toString();
						StringBuilder i7 = new StringBuilder(); for (; k < arr.length; k++) { if (k > 0) i7.append(","); i7.append(arr[k]); } String ri7 = i7.toString();
						StringBuilder i8 = new StringBuilder(); for (int i = 0; i < arr.length; i++, k++) { if (i > 0) i8.append(","); i8.append(arr[i]); } String ri8 = i8.toString();
						StringBuilder i9 = new StringBuilder(); for (k = 0; k < arr.length; k++) { if (k > 0) i9.append(","); i9.append(arr[k]); } String ri9 = i9.toString();
						StringBuilder i10 = new StringBuilder(); for (int i = 0, j = 0; i < arr.length; i++) { if (i > 0) i10.append(","); i10.append(arr[i]); } String ri10 = i10.toString();
						StringBuilder i11 = new StringBuilder(); for (int i = 0; i < arr.length; i++) i11.append(arr[i]); String ri11 = i11.toString();
						StringBuilder i12 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) i12.append(","); i12.append(arr[i]); i12.append("!"); } String ri12 = i12.toString();
						StringBuilder i13 = new StringBuilder(); for (int i = 0; k < arr.length; i++) { if (i > 0) i13.append(","); i13.append(arr[i]); } String ri13 = i13.toString();
						StringBuilder i14 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { i14.append(","); i14.append(arr[i]); } String ri14 = i14.toString();
						StringBuilder i15 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) i15.append(","); else i15.append("x"); i15.append(arr[i]); } String ri15 = i15.toString();
						StringBuilder i16 = new StringBuilder(); for (int i = 0; i < arr.length; i--) { if (i > 0) i16.append(","); i16.append(arr[i]); } String ri16 = i16.toString();
						StringBuilder i17 = new StringBuilder(); for (int i = 0; i < arr.length; --i) { if (i > 0) i17.append(","); i17.append(arr[i]); } String ri17 = i17.toString();
						StringBuilder i18 = new StringBuilder(); for (int i = 0; i < arr.length; k++) { if (i > 0) i18.append(","); i18.append(arr[i]); } String ri18 = i18.toString();
						StringBuilder i19 = new StringBuilder(); for (int i = 0; i < arr.length; ++k) { if (i > 0) i19.append(","); i19.append(arr[i]); } String ri19 = i19.toString();
						StringBuilder i20 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (k > 0) i20.append(","); i20.append(arr[i]); } String ri20 = i20.toString();
						StringBuilder i21 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i < 0) i21.append(","); i21.append(arr[i]); } String ri21 = i21.toString();
						StringBuilder i22 = new StringBuilder(); for (int i = 0; i < box.count; i++) { if (i > 0) i22.append(","); i22.append(arr[i]); } String ri22 = i22.toString();
						StringBuilder i23 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) i23.append(","); i23.append(arr2[i]); } String ri23 = i23.toString();
						StringBuilder i24 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (i > 0) i24.append(","); i24.append(arr[k]); } String ri24 = i24.toString();
						StringBuilder i25 = new StringBuilder(); for (int i = 0; i < size(); i++) { if (i > 0) i25.append(","); i25.append(list.get(i)); } String ri25 = i25.toString();
						StringBuilder i26 = new StringBuilder(); for (int i = 0; i < list.size(); i++) { if (i > 0) i26.append(","); i26.append(get(i)); } String ri26 = i26.toString();
						StringBuilder i27 = new StringBuilder(); for (int i = 0; i < list.size(); i++) { if (i > 0) i27.append(","); i27.append(list2.get(i)); } String ri27 = i27.toString();
						StringBuilder i28 = new StringBuilder(); for (int i = 0; i < list.size(); i++) { if (i > 0) i28.append(","); i28.append(list.get(k)); } String ri28 = i28.toString();
						StringBuilder i29 = new StringBuilder(); for (int i = 0; i < arr.length; i++) { if (otherFlag) i29.append(","); i29.append(arr[i]); } String ri29 = i29.toString();
						StringBuilder i30 = new StringBuilder(); for (int i = 0; i < k; i++) { if (i > 0) i30.append(","); i30.append(arr[i]); } String ri30 = i30.toString();
						StringBuilder i31 = new StringBuilder(); for (int i = 0; i < k; i++) { if (i > 0) i31.append(","); i31.append(list.get(i)); } String ri31 = i31.toString();
						// Type & tail-use negative branches
						StringBuilder t1 = new StringBuilder(); for (int i = 0; i < mat.length; i++) { if (i > 0) t1.append(","); t1.append(mat[i]); } String rt1 = t1.toString();
						StringBuilder t2 = new StringBuilder(); for (int i = 0; i < primArr.length; i++) { if (i > 0) t2.append(","); t2.append(primArr[i]); } String rt2 = t2.toString();
						StringBuilder t3 = new StringBuilder(); boolean ft3 = true; for (Object s : raw) { if (ft3) ft3 = false; else t3.append(","); t3.append(s); } String rt3 = t3.toString();
						StringBuilder t4 = new StringBuilder(); boolean ft4 = true; for (Integer s : ints) { if (ft4) ft4 = false; else t4.append(","); t4.append(s); } String rt4 = t4.toString();
						StringBuilder t5 = new StringBuilder(); boolean ft5 = true; for (String s : list) { if (ft5) ft5 = false; else t5.append(","); t5.append(s); } String rt5 = t5.toString() + t5.toString();
						StringBuilder t6 = new StringBuilder(); boolean ft6 = true; for (String s : list) { if (ft6) ft6 = false; else t6.append(","); t6.append(s); } int rt6 = t6.length();
						StringBuilder t7 = new StringBuilder(); boolean ft7 = true; for (String s : list) { if (ft7) ft7 = false; else t7.append(","); t7.append(s); } String rt7 = t7.toString(); t7.append("tail");
						StringBuilder t8 = new StringBuilder(); boolean ft8 = true; for (String s : unknownIter) { if (ft8) ft8 = false; else t8.append(","); t8.append(s); } String rt8 = t8.toString();
						StringBuilder t9 = new StringBuilder(); boolean ft9 = true; for (String s : notIter) { if (ft9) ft9 = false; else t9.append(","); t9.append(s); } String rt9 = t9.toString();
						StringBuilder toString = new StringBuilder(); boolean ft10 = true; for (String s : list) { if (ft10) ft10 = false; else toString.append(","); toString.append(s); } String rt10 = other.toString();
					}
				}
				""");
	}

	@Test
	void stringBuilderCleanUp() {
		Map<String, String> sbOpts = Map.of("cleanup.stringbuilder", "true");
		String sbOut = applyIdempotent(ModernizationCleanUps.stringBuilder(), sbOpts, """
				import java.util.function.Function;
				class Demo {
					static class Holder { String s; String s() { return s; } }
					String s;
					String join(String a, String b, Holder other, UnknownHolder unknown) {
						String s = "";
						s += unknown.s;
						s += (unknown).s;
						s += unknown.s();
						String t = "[";
						t += s;
						t += "]";
						String u = a;
						u += b;
						u += "!";
						String copy = "";
						copy = u;
						Function<String, Integer> fn = s2 -> s2.length();
						Function<String, Integer> shadowed = s -> s.length();
						return this.s + other.s + other.s() + unknown.s + (unknown).s + unknown.s() + t + copy + fn.apply(a) + shadowed.apply(b);
					}
				}
				""");
		assertThat(sbOut).contains("StringBuilder s = new StringBuilder();")
				.contains("s.append(unknown.s);")
				.contains("s.append((unknown).s);")
				.contains("s.append(unknown.s());")
				.contains("StringBuilder t = new StringBuilder(\"[\");")
				.contains("StringBuilder u = new StringBuilder().append(a);")
				.contains("copy = u.toString();")
				.contains("other.s + other.s() + unknown.s + (unknown).s + unknown.s()")
				.contains("s -> s.length()")
				.contains("return this.s + other.s + other.s() + unknown.s + (unknown).s + unknown.s() + t.toString() + copy");
		assertUnchanged(ModernizationCleanUps.stringBuilder(), sbOpts, """
				import java.util.Map;
				import java.util.function.Supplier;
				class Demo {
					String s;
					void noop() {}
					void twoStmts(String a) { String s0 = ""; s0 += a; }
					void endOfBlock(String a, String b) { String s4 = ""; s4 += a; s4 += b; }
					void negatives(String a, String b, Map<String, String> map) {
						String s1; s1 += a; s1 += b; int x1 = s1.length();
						String s2 = null; s2 += a; s2 += b; int x2 = s2.length();
						int n = 0; n += 1; n += 2; int rn = n;
						String s3 = ""; s3 += a; int x = s3.length();
						String s5 = ""; s5 += a; s5 += b; s5 = "z"; int y = s5.length();
						String s6 = ""; s6 += a; a += b; int z = s6.length();
						String s7 = ""; s7 += a; s7 = b; int w = s7.length();
						String s8 = ""; s8 += a; noop(); int q = s8.length();
						String s9 = ""; s9 += a; this.s += b; int q9 = s9.length();
						String selfRef = "a"; selfRef += map.get(selfRef); selfRef += "!"; int rSelf = selfRef.length();
						String selfCall = "a"; selfCall += selfCall.toUpperCase(); selfCall += "!"; int rSelf2 = selfCall.length();
						String lblRhs = "a"; lblRhs += ((Supplier<String>) () -> { lblRhs: { break lblRhs; } return ""; }).get(); lblRhs += "!"; int rLbl1 = lblRhs.length();
						String lblTail = "a"; lblTail += a; lblTail += b; lblTail: { break lblTail; } int rLbl2 = lblTail.length();
					}
				}
				""");
	}

	@Test
	void collectionCloningAndSystemPropertyBooleanCleanUps() {
		Map<String, String> colOpts = Map.of("cleanup.collection_cloning", "true");
		String colOut = applyIdempotent(ModernizationCleanUps.collectionCloning(), colOpts, """
				import java.util.*;
				class Demo {
					Collection<String> f(List<String> src, SortedSet<String> sorted) {
						List<String> a = new ArrayList<>();
						a.addAll(src);
						Set<String> hs = new HashSet<>();
						hs.addAll(sorted);
						Set<String> t = new TreeSet<>();
						t.addAll(src);
						return t;
					}
				}
				""");
		assertThat(colOut).contains("new ArrayList<>(src)").contains("new HashSet<>(sorted)").contains("new TreeSet<>(src)").doesNotContain("addAll");
		assertUnchanged(ModernizationCleanUps.collectionCloning(), colOpts, """
				import java.util.*;
				import java.util.concurrent.*;
				class Demo {
					void f(List<String> src, SortedSet<String> sorted, Collection<String> other) {
						Set<String> ts = new TreeSet<>(); ts.addAll(sorted);
						Set<String> cs = new ConcurrentSkipListSet<>(); cs.addAll(sorted);
						Queue<String> pq = new PriorityQueue<>(); pq.addAll(src);
						Queue<String> pbq = new PriorityBlockingQueue<>(); pbq.addAll(src);
						List<String> sized = new ArrayList<>(10); sized.addAll(src);
						List<String> anon = new ArrayList<>() {}; anon.addAll(src);
						List<String> wrongTarget = new ArrayList<>(); other.addAll(src);
						List<String> wrongArg = new ArrayList<>(); wrongArg.addAll("notACollection");
						List<String> sep = new ArrayList<>(); int k = 0; sep.addAll(src);
						List<String> last = new ArrayList<>();
					}
				}
				""");

		Map<String, String> propOpts = Map.of(
				"cleanup.system_property", "true",
				"cleanup.system_property_boolean", "true");
		String propSrc = "class Demo { boolean f(String k) { return Boolean.parseBoolean(System.getProperty(\"flag\")) && Boolean.parseBoolean(System.getProperty(k)); } }";
		assertUnchanged(ModernizationCleanUps.systemPropertyBoolean(), Map.of("cleanup.system_property", "true"), propSrc);
		assertUnchanged(ModernizationCleanUps.systemPropertyBoolean(), Map.of("cleanup.system_property_boolean", "true"), propSrc);
		String propOut = applyIdempotent(ModernizationCleanUps.systemPropertyBoolean(), propOpts, propSrc);
		assertThat(propOut).contains("Boolean.getBoolean(\"flag\") && Boolean.getBoolean(k)");
		assertUnchanged(ModernizationCleanUps.systemPropertyBoolean(), propOpts, """
				class Demo {
					static class Other {
						static boolean parseBoolean(String s) { return true; }
						static String getProperty(String k) { return k; }
					}
					static boolean parseBoolean(String s) { return true; }
					static String getProperty(String k) { return k; }
					void f() {
						int p0 = Integer.parseInt(System.getProperty("k", "0"));
						int p1 = Integer.parseInt(System.getProperty("k"));
						long l1 = Long.parseLong(System.getProperty("k", "3000000000"));
						int bad = Integer.parseInt(System.getProperty("k", "invalid"));
						boolean b1 = Boolean.parseBoolean(System.getProperty("k", "true"));
						boolean b2 = parseBoolean(System.getProperty("k"));
						boolean b3 = Boolean.parseBoolean(getProperty("k"));
						boolean b4 = Boolean.parseBoolean("true");
						boolean b5 = Other.parseBoolean(System.getProperty("k"));
						boolean b6 = Boolean.parseBoolean(Other.getProperty("k"));
						boolean b7 = Boolean.valueOf(System.getProperty("k"));
					}
				}
				""");
	}

	@Test
	void bitwiseConditionalAndInvertEqualsCleanUps() {
		Map<String, String> bitOpts = Map.of("cleanup.bitwise_conditional_expression", "true");
		String bitOut = applyIdempotent(ExpressionCleanUps.bitwiseConditionalExpression(), bitOpts, """
				class Demo {
					boolean f(int x, int y, long l) {
						return ((x & 2) > 0) && (0 < (4 & x)) && ((x & y & 8) > 0) && ((l & 0xFFL) > 0L)
							&& ((x & (byte) 1) > 0) && ((x & (short) 1) > 0) && ((x & 0) > 0);
					}
				}
				""");
		assertThat(bitOut).contains("(x & 2) != 0")
				.contains("0 != (4 & x)")
				.contains("(x & y & 8) != 0")
				.contains("(l & 0xFFL) != 0L")
				.contains("(x & (byte) 1) != 0")
				.contains("(x & (short) 1) != 0")
				.contains("(x & 0) != 0");
		assertUnchanged(ExpressionCleanUps.bitwiseConditionalExpression(), bitOpts, """
				class Demo {
					boolean f(int a, int b, int c) {
						return ((a & b) > 0) && ((a & b & c) > 0) && ((a & 0x8000_0000) > 0)
							&& ((a & -1) > 0) && ((a | 2) > 0) && ((a ^ 2) > 0)
							&& ((a & 2) > 1) && ((a & 2) > b) && ((a & 2) == 0)
							&& (0 == (a & 2)) && (0 >= (a & 2)) && (a > 0) && ((a & 'a') > 0);
					}
				}
				""");

		Map<String, String> invOpts = Map.of("cleanup.invert_equals", "true");
		String invOut = applyIdempotent(ExpressionCleanUps.invertEquals(), invOpts, """
				class Demo {
					enum Kind { A }
					static final String CONST = "v";
					Object initOther;
					boolean initCheck = initOther.equals(this);
					boolean same(Object o) { return o.equals(this); }
					boolean equals(Object a, Object b) { return a.equals(this); }
					boolean check(String s, String p, Object other, Kind k) {
						boolean r1 = s.equals("ok");
						boolean r2 = s.equalsIgnoreCase("ok");
						boolean r3 = s.equals(CONST);
						boolean r4 = s.equalsIgnoreCase(CONST);
						boolean r5 = k.equals(Kind.A);
						boolean r6 = s.equals("p:" + p);
						boolean r7 = other.equals(this);
						boolean r8 = s.equals(\"\"\"
								hi\"\"\");
						boolean r9 = s.equals(this.CONST);
						return r1 && r2 && r3 && r4 && r5 && r6 && r7 && r8 && r9;
					}
				}
				""");
		assertThat(invOut).contains("initCheck = this.equals(initOther);")
				.contains("return this.equals(o);")
				.contains("return this.equals(a);")
				.contains("\"ok\".equals(s)")
				.contains("\"ok\".equalsIgnoreCase(s)")
				.contains("CONST.equals(s)")
				.contains("CONST.equalsIgnoreCase(s)")
				.contains("Kind.A.equals(k)")
				.contains("(\"p:\" + p).equals(s)")
				.contains("this.equals(other)")
				.contains("\"\"\"\n\t\t\t\thi\"\"\".equals(s)")
				.contains("this.CONST.equals(s)");
		assertUnchanged(ExpressionCleanUps.invertEquals(), invOpts, """
				class Demo {
					enum Kind { A }
					static final String CONST = "v";
					static final int NUM = 1;
					static final String RUNTIME = nextStatic();
					static String STATIC_MUT = "m";
					final String INST_FINAL = "i";
					static String nextStatic() { return ""; }
					String next() { return ""; }
					boolean equals(Object a, Object b) { return false; }
					boolean equalsIgnoreCase(Object a) { return false; }
					@Override public boolean equals(Object other) { return other.equals(this); }
					boolean f(Demo otherDemo, String a, String b, Object o, Kind k) {
						return "ok".equals("b")
							&& \"\"\"
								hi\"\"\".equals("b")
							&& this.equals("b")
							&& CONST.equals("b")
							&& Kind.A.equals(Kind.A)
							&& ("p:" + a).equals("b")
							&& next().equals("p:" + a)
							&& a.equals("p:" + next())
							&& a.equals(b)
							&& a.equalsIgnoreCase(b)
							&& a.equals(NUM) == false
							&& a.equals(RUNTIME)
							&& a.equals(STATIC_MUT)
							&& a.equals(INST_FINAL)
							&& a.equals(unknownName)
							&& a.equals(UnknownType.CONST)
							&& o.equals(1 + 2)
							&& o.equals(a == b)
							&& otherDemo.equalsIgnoreCase(this)
							&& otherDemo.equalsIgnoreCase(Kind.A)
							&& otherDemo.equals("ok", "b")
							&& equals("ok")
							&& a.compareTo("ok") == 0;
					}
				}
				""");
	}

	@Test
	void structuralControlFlowCleanUpsAreSafeAndSemanticallyExact() {
		// Return expression (#17)
		Map<String, String> retOpts = Map.of("cleanup.return_expression", "true");
		String retOut = applyIdempotent(ControlFlowCleanUps.returnExpression(), retOpts, """
				class Demo {
					int a(int x) { final int r = x + 1; return r; }
					int b(int x) { var r = x * 2; return r; }
				}
				""");
		assertThat(retOut).contains("return x + 1;").contains("return x * 2;").doesNotContain("int r").doesNotContain("var r");
		assertUnchanged(ControlFlowCleanUps.returnExpression(), retOpts, """
				import java.util.Optional;
				import java.util.function.Supplier;
				class Demo {
					@SuppressWarnings("unchecked")
					Optional<String> annotated(Optional<?> opt) {
						@SuppressWarnings("unchecked")
						var typed = (Optional<String>) opt;
						return typed;
					}
					Object widened() { Integer n = Integer.valueOf(1); return n; }
					int[] arrayInit() { int[] a = { 1, 2 }; return a; }
					int otherVar(int x) { int r = x; return x; }
					int notRet(int x) { int r = x; r++; return r; }
					int exprRet(int x) { int r = x; return r + 1; }
					int multiFrag(int x) { int r = x, y = 0; return r; }
					int uninit() { int r; return r; }
					void voidEnd(int x) { int r = x; }
					void voidRet(int x) { int r = x; return; }
					UnknownType unresolved() { UnknownType u = null; return u; }
					Object inLambda() { Supplier<Object> s = () -> { Object o = ""; return o; }; return s; }
				}
				""");

		// Embedded if (#18)
		Map<String, String> embOpts = Map.of("cleanup.embedded_if", "true");
		String embOut = applyIdempotent(ControlFlowCleanUps.embeddedIf(), embOpts, """
				class Demo {
					void run() {}
					int f(int x, boolean a, boolean b, boolean c, boolean d) {
						/*before*/if (x > 10) { if (a) { /*inside*/ return 1; } }/*after*/
						if (a || b) { if (c || d) { return 2; } }
						if ((a || b)) { if (c) return 3; }
						if (a ? b : c) { if (d) return 4; }
						if (a) if (b) return 5;
						if (a) { return 6; } else { if (b) { if (c) { return 7; } } }
						if (a) { run(); if (b) { if (c) { return 8; } } }
						if (a) { // keep outer comment
							if (b) { if (c) { return 9; } }
						}
						return 0;
					}
				}
				""");
		assertThat(embOut).contains("if (x > 10 && a)")
				.contains("if ((a || b) && (c || d))")
				.contains("if ((a || b) && c)")
				.doesNotContain("((a || b))")
				.contains("if ((a ? b : c) && d)")
				.contains("if (a && b)\n\t\t\treturn 5;")
				.contains("if (b && c) { return 7; }")
				.contains("if (b && c) { return 8; }")
				.contains("if (b && c) { return 9; }")
				.doesNotContain("(x > 10)");
		// 3-deep nested if rewrites outer+middle on one pass without ASTRewrite conflict (kills visit return-false mutant).
		String threeDeep = apply(ControlFlowCleanUps.embeddedIf(), embOpts,
				"class Demo { int f(boolean a, boolean b, boolean c) { if (a) { if (b) { if (c) { return 1; } } } return 0; } }");
		assertThat(threeDeep).contains("if (a && b) { if (c) { return 1; } }");
		assertUnchanged(ControlFlowCleanUps.embeddedIf(), embOpts, """
				class Demo {
					String f(boolean a, boolean b) {
						if (a) {/*c*/if (b) {
								return \"\"\"
										  indented
										\"\"\";
							}
						}
						if (a) { /* multi
								line */
							if (b) { return "x"; }
						}
						if (a) { if (b) { return "y"; }/*trailing*/}
						if (a) { if (b) { return "z"; } else { return "w"; } }
						if (a) { if (b) { return "q"; } } else { return "r"; }
						return "";
					}
				}
				""");

		// Extract increment (#20)
		Map<String, String> incOpts = Map.of("cleanup.extract_increment", "true");
		String incOut = applyIdempotent(ControlFlowCleanUps.extractIncrement(), incOpts, """
				class Demo {
					int f(int x, boolean cond) {
						int a = x++;
						int b = ++x;
						int c = x--;
						int d = --x;
						a = (x++) + 1 + 2;
						b = -(--x);
						boolean ok = (x++ > 0) && cond;
						boolean bitAnd = cond & (x++ > 0);
						boolean bitOr = cond | (x++ > 0);
						return a + b + c + d + (ok && bitAnd && bitOr ? 1 : 0);
					}
				}
				""");
		assertThat(incOut)
				.containsPattern("int a = x;\\s*x\\+\\+;")
				.containsPattern("x\\+\\+;\\s*int b = x;")
				.containsPattern("int c = x;\\s*x--;")
				.containsPattern("x--;\\s*int d = x;")
				.containsPattern("a = \\(x\\) \\+ 1 \\+ 2;\\s*x\\+\\+;")
				.containsPattern("x--;\\s*b = -\\(x\\);")
				.containsPattern("boolean ok = \\(x > 0\\) && cond;\\s*x\\+\\+;")
				.containsPattern("boolean bitAnd = cond & \\(x > 0\\);\\s*x\\+\\+;")
				.containsPattern("boolean bitOr = cond \\| \\(x > 0\\);\\s*x\\+\\+;");
		assertUnchanged(ControlFlowCleanUps.extractIncrement(), incOpts, """
				import java.util.function.Function;
				class Demo {
					int field;
					int parse(int v) { return v; }
					void process(int a, int b) {}
					int retInc(int x) { return x++; }
					int f(int i, int j, int[] arr, boolean cond) {
						try { process(i++, 0); } catch (RuntimeException e) { return i; }
						arr[i++] = parse(j);
						arr[0] = i++;
						j = parse(i++);
						process(parse(j), ++i);
						int d = j / 2 + ++i;
						int d2 = i++ + j / 2;
						int m = j % 2 + ++i;
						int m2 = i++ + j % 2;
						int extThrow = 1 + 2 + parse(j) + (i++);
						int preThrow = -(parse(j) + i++);
						int t = cond ? i++ : 0;
						boolean scAnd = cond && i++ > 0;
						boolean scOr = cond || i++ > 0;
						int twice = i++ + i;
						int multi = i++ + j++;
						int fld = field++;
						int thisFld = this.field++;
						int unres = unknownVar++;
						int mf = i++, mf2 = 0;
						int neg = -i;
						Function<Integer, Integer> fn = v -> v++;
						i++;
						++i;
						i--;
						--i;
						return d + d2 + m + m2 + extThrow + preThrow + t + twice + multi + fld + thisFld + unres + mf + mf2 + neg + fn.apply(0) + (scAnd || scOr ? 1 : 0);
					}
				}
				""");

		// Control flow merge (#21)
		Map<String, String> mergeCfOpts = Map.of("cleanup.controlflow_merge", "true");
		String mergeCfOut = applyIdempotent(ControlFlowCleanUps.controlFlowMerge(), mergeCfOpts, """
				class Demo {
					boolean fieldFlag;
					int shadowed;
					void log(double v) {}
					void fallback(double v) {}
					void work() {}
					int f(boolean a, boolean b, boolean c, double d, int n) {
						int r = 0;
						if (a) { r = 1; log(r); } else { r = 2; log(r); }
						if (d < 0.0) { log(d); } else { fallback(d); log(d); }
						if (n < 0) { log(n); } else { fallback(n); log(n); }
						if (!a) { log(4); } else { fallback(4); log(4); }
						if (a) { work(); log(1); } else { log(1); }
						if (a && b && c) { log(2); } else { log(2); }
						if (!a) { log(12); } else { log(12); }
						if (true) log(3); else log(3);
						if (!a) { int unused1 = 1; log(5); } else { int unused2 = 2; log(5); }
						if (this.fieldFlag) { log(6); } else { log(6); }
						if (a) { if (b) { log(7); } else { log(7); } }
						if (a) {} else { if (b) { log(8); } else { log(8); } }
						if (a) { work(); } else { if (b) { log(9); } else { log(9); } }
						if (a) { int t = 1; log(t); } else { if (b) { log(10); } else { log(10); } }
						if (n / 2 == 0) { if (b) { log(11); } else { log(11); } } else { if (b) { log(11); } else { log(11); } }
						if (a) { int shadowed = 1; log(shadowed); } else { if (b) { log(13); } else { log(13); } log(shadowed); }
						if (n % 2 == 0) { log(14); } else { work(); log(14); }
						if (n % 2 == 0) { work(); log(15); } else { log(15); }
						return r;
					}
				}
				""");
		assertThat(mergeCfOut)
				.containsPattern("if \\(a\\) \\{\\s*r = 1;\\s*\\} else \\{\\s*r = 2;\\s*\\}\\s*log\\(r\\);")
				.containsPattern("if \\(!\\(d < 0\\.0\\)\\) \\{\\s*fallback\\(d\\);\\s*\\}\\s*log\\(d\\);")
				.doesNotContain("d >= 0.0")
				.containsPattern("if \\(n >= 0\\) \\{\\s*fallback\\(n\\);\\s*\\}\\s*log\\(n\\);")
				.containsPattern("if \\(a\\) \\{\\s*fallback\\(4\\);\\s*\\}\\s*log\\(4\\);")
				.containsPattern("if \\(a\\) \\{\\s*work\\(\\);\\s*\\}\\s*log\\(1\\);")
				.doesNotContain("if (a && b && c)")
				.doesNotContain("if (true)")
				.doesNotContain("if (this.fieldFlag)")
				.containsPattern("if \\(n % 2 != 0\\) \\{\\s*work\\(\\);\\s*\\}\\s*log\\(14\\);")
				.containsPattern("if \\(n % 2 == 0\\) \\{\\s*work\\(\\);\\s*\\}\\s*log\\(15\\);")
				.containsPattern("if \\(n / 2 == 0\\) \\{\\s*log\\(11\\);\\s*\\} else \\{\\s*log\\(11\\);\\s*\\}")
				.containsOnlyOnce("log(2);")
				.containsOnlyOnce("log(12);")
				.containsOnlyOnce("log(3);")
				.containsOnlyOnce("log(5);")
				.containsOnlyOnce("log(6);")
				.containsOnlyOnce("log(7);")
				.containsOnlyOnce("log(8);")
				.containsOnlyOnce("log(9);")
				.containsOnlyOnce("log(10);")
				.containsOnlyOnce("log(13);");
		// Single-pass merge with nested mergeable if exercises returning false from visit().
		String cfSinglePass = apply(ControlFlowCleanUps.controlFlowMerge(), mergeCfOpts,
				"class Demo { void log(int v) {} void f(boolean a, boolean b) { if (a) { if (b) { log(1); } else { log(1); } log(2); } else { log(2); } } }");
		assertThat(cfSinglePass).contains("if (b) { log(1); } else { log(1); }").containsOnlyOnce("log(2);");
		assertUnchanged(ControlFlowCleanUps.controlFlowMerge(), mergeCfOpts, """
				class Demo {
					volatile boolean volField;
					Boolean boxedField;
					boolean flagField;
					int shadowed;
					boolean side() { return true; }
					void x() {}
					void f(Demo other, int a, int b, Boolean boxed, boolean c, boolean d) {
						if (a % b == 0) { x(); } else { x(); }
						if (boxed) { x(); } else { x(); }
						if (!boxed) { x(); } else { x(); }
						if (c && side()) { x(); } else { x(); }
						if (c && d && side()) { x(); } else { x(); }
						if (unknownFlag) { x(); } else { x(); }
						if (this.volField) { x(); } else { x(); }
						if (this.boxedField) { x(); } else { x(); }
						if (this.unknownField) { x(); } else { x(); }
						if ((other).flagField) { x(); } else { x(); }
						if (++a > 0) { x(); } else { x(); }
						if (c) { int shadowed = 1; System.out.println(shadowed); } else { System.out.println(shadowed); }
						if (c) { System.out.println(shadowed); } else { int shadowed = 2; System.out.println(shadowed); }
						if (c) { if (d) { x(); } } else if (d) { x(); }
						if (c) {} else { x(); }
						if (c) { x(); } else {}
					}
				}
				""");

		// Pull out if from if-else (#22)
		Map<String, String> pullIfOpts = Map.of("cleanup.pull_out_if_from_if_else", "true");
		String pullIfOut = applyIdempotent(ControlFlowCleanUps.pullOutIfFromIfElse(), pullIfOpts, """
				class Demo {
					boolean fieldFlag;
					int f(boolean a, boolean b, boolean c) {
						int r = 0;
						if (a) { if (b) { r = 1; } } else { if (b) { r = 2; } }
						if (this.fieldFlag) { if (b) r = 3; } else { if (b) r = 4; }
						if (c) { if (a) { if (b) { r = 5; } } else { if (b) { r = 6; } } }
						if (c) { r = 7; } else { if (a) { if (b) { r = 8; } } else { if (b) { r = 9; } } }
						return r;
					}
				}
				""");
		assertThat(pullIfOut)
				.containsPattern("if \\(b\\) \\{\\s*if \\(a\\) \\{\\s*r = 1;\\s*\\} else \\{\\s*r = 2;\\s*\\}\\s*\\}")
				.containsPattern("if \\(b\\) \\{\\s*if \\(this\\.fieldFlag\\)\\s*r = 3;\\s*else\\s*r = 4;\\s*\\}")
				.containsPattern("if \\(b\\) \\{\\s*if \\(a\\) \\{\\s*r = 5;\\s*\\} else \\{\\s*r = 6;\\s*\\}\\s*\\}")
				.containsPattern("if \\(b\\) \\{\\s*if \\(a\\) \\{\\s*r = 8;\\s*\\} else \\{\\s*r = 9;\\s*\\}\\s*\\}");
		// Single-pass pullOut with nested pullable if exercises returning false from visit().
		String pullSinglePass = apply(ControlFlowCleanUps.pullOutIfFromIfElse(), pullIfOpts,
				"class Demo { void f(boolean a, boolean b, boolean c, boolean d) { int r = 0; if (a) { if (b) { if (c) { if (d) { r = 1; } } else { if (d) { r = 2; } } } } else { if (b) { r = 3; } } } }");
		assertThat(pullSinglePass).contains("if (b) {").contains("if (c) { if (d) { r = 1; } }");
		assertUnchanged(ControlFlowCleanUps.pullOutIfFromIfElse(), pullIfOpts, """
				class Demo {
					static volatile boolean vol;
					volatile boolean instVol;
					static String s = "outer";
					void use(String v) {}
					void f(int a, int b, boolean flag, Boolean boxed, int[] arr, Object x, String ref) {
						if (a / b > 0) { if (flag) { use(ref); } } else { if (flag) { use(ref); } }
						if (vol) { if (flag) { use(ref); } } else { if (flag) { use(ref); } }
						if (this.instVol) { if (flag) { use(ref); } } else { if (flag) { use(ref); } }
						if (boxed) { if (flag) { use(ref); } } else { if (flag) { use(ref); } }
						if (arr[0] > 0) { if (flag) { use(ref); } } else { if (flag) { use(ref); } }
						if (s == ref) { if (x instanceof String s) { use(s); } } else { if (x instanceof String s) { use(s); } }
						if (flag) { if (a == 1) { use(ref); } } else { if (a == 2) { use(ref); } }
						if (flag) { if (a == 1) { use(ref); } else { use(ref); } } else { if (a == 1) { use(ref); } }
						if (flag) { if (a == 1) { use(ref); } } else { if (a == 1) { use(ref); } else { use(ref); } }
						if (flag) { use(ref); } else { if (a == 1) { use(ref); } }
						if (flag) { if (a == 1) { use(ref); } } else { use(ref); }
					}
				}
				""");

		// Break loop (#23)
		Map<String, String> brkOpts = Map.of("cleanup.break_loop", "true");
		String brkOut = applyIdempotent(ControlFlowCleanUps.breakLoop(), brkOpts, """
				class Demo {
					boolean f(int[] a, int n) {
						boolean found = false;
						for (int x : a) { if (x == 5) { found = true; } }
						boolean found2 = false;
						for (int x : a) if (x == 6) found2 = true;
						int idx = -1;
						for (int i = 0; i < n; i++) { if (i == 3) { idx = 1; } }
						char ch = 'a';
						for (int i = 0; ; i++) { if (i == 2) { ch = 'b'; } }
						String label = "";
						for (int x : a) { if (x == 7) { label = "hit"; } }
						String nulled = "x";
						for (int x : a) { if (x == 8) { nulled = null; } }
						return found && found2 && idx > 0 && ch == 'b' && label != null && nulled == null;
					}
				}
				""");
		assertThat(brkOut)
				.containsPattern("found = true;\\s*break;")
				.containsPattern("found2 = true;\\s*break;")
				.containsPattern("idx = 1;\\s*break;")
				.containsPattern("ch = 'b';\\s*break;")
				.containsPattern("label = \"hit\";\\s*break;")
				.containsPattern("nulled = null;\\s*break;");
		assertUnchanged(ControlFlowCleanUps.breakLoop(), brkOpts, """
				import java.util.List;
				class Demo {
					int next() { return 1; }
					void work() {}
					boolean f(byte[] expected, byte[] actual, Integer[] boxed, List<Integer> list, int n) {
						boolean mismatch = false;
						for (int i = 0; i < expected.length; i++) { if (expected[i] != actual[i]) { mismatch = true; } }
						for (int i = 0; i < next(); i++) { if (i == 1) { mismatch = true; } }
						boolean found = false;
						for (int x : boxed) { if (x == 5) { found = true; } }
						for (int x : unknownArr) { if (x == 5) { found = true; } }
						for (UnknownElem x : expected) { if (n == 5) { found = true; } }
						boolean foundList = false;
						for (int x : list) { if (x == 5) { foundList = true; } }
						boolean asserted = false;
						for (byte x : expected) { assert x >= 0; if (x == 1) { asserted = true; } }
						for (byte x : expected) { work(); }
						for (byte x : expected) { if (x == 1) { found = true; } else { work(); } }
						for (byte x : expected) { if (x == 1) { work(); } }
						int count = 0;
						for (byte x : expected) { if (x == 1) { count += 1; } }
						for (byte x : expected) { if (x == 1) { actual[0] = 1; } }
						for (byte x : expected) { if (x == 1) { unknownTarget = true; } }
						boolean readBack = false;
						for (byte x : expected) { if (x == 1 && !readBack) { readBack = true; } }
						for (byte x : expected) { if (next() == 1) { found = true; } }
						int nonLit = 0;
						for (int i = 0; i < n; i++) { if (i == 1) { nonLit = i; } }
						return mismatch && found && foundList && asserted && readBack && nonLit == 0 && count == 0;
					}
				}
				""");
	}

	@Test
	void singleUsedFieldCleanUp() {
		Map<String, String> fieldOpts = Map.of("cleanup.single_used_field", "true");
		String fieldOut = applyIdempotent(ModernizationCleanUps.singleUsedField(), fieldOpts, """
				class Demo {
					static class Box { int x; }
					static class Other { int sameName; }
					private int temp;
					private Box box;
					private int plain;
					private int sameName;
					int calc(int a, Other o) {
						this.temp = a * 2;
						box = new Box();
						plain = 1;
						this.sameName = o.sameName + 1;
						return this.temp + this.box.x + box.x + plain + this.sameName;
					}
				}
				""");
		assertThat(fieldOut).contains("int temp = a * 2;")
				.contains("Box box = new Box();")
				.contains("int plain = 1;")
				.contains("int sameName = o.sameName + 1;")
				.contains("return temp + box.x + box.x + plain + sameName;")
				.doesNotContain("private int temp;")
				.doesNotContain("private Box box;")
				.doesNotContain("private int plain;")
				.doesNotContain("private int sameName;");

		assertUnchanged(ModernizationCleanUps.singleUsedField(), fieldOpts, """
				class Demo {
					public int pub;
					@Deprecated private int annotated;
					private static int shared;
					private int m1, m2;
					private int withInit = 0;
					private int inOtherField;
					private int dep = inOtherField;
					private int unused;
					private int multi;
					private int stateful;
					private int otherAccess;
					private int otherFieldAccess;
					private int inCtor;
					private int readFirst;
					private int compound;
					private int rhsFirst;
					private int inExpr;
					private int inBlock;
					private int inInit;
					private int inInner;
					private int inAnon;
					private int inLambda;
					private int qualThis;
					{ inInit = 1; int k = inInit; }
					Demo() { inCtor = 1; int k = inCtor; }
					class Inner { void f() { inInner = 1; int k = inInner; } }
					void a() {
						Runnable r = new Runnable() { public void run() { inAnon = 1; int k = inAnon; } };
						Runnable lam = () -> { inLambda = 1; int k = inLambda; };
						int u = unknownVar;
						pub = 1; m1 = 1; withInit = 1; inOtherField = 1;
						Demo.this.qualThis = 1;
						annotated = 1; shared = 1; multi = 1; stateful = stateful + 1;
						int b = readFirst;
						compound += 1;
						int c = 0; c = rhsFirst;
						if ((inExpr = 1) > 0) {}
						if (true) { inBlock = 1; }
						System.out.println(pub + m1 + withInit + inOtherField + Demo.this.qualThis + annotated + shared + multi + stateful + u + b + c + r.hashCode() + lam.hashCode());
					}
					void b(Demo d) { multi = 2; this.otherAccess = 1; this.otherFieldAccess = 1; System.out.println(multi + d.otherAccess + (d).otherFieldAccess); }
				}
				""");
	}

	@Test
	void switchArrowRulesConvertsColonSwitchesAndGuardsUnsafeCases() {
		ICleanUp cleanUp = ControlFlowCleanUps.switchArrowRules();
		Map<String, String> opts = Map.of("cleanup.convert_to_switch_expressions", "true");
		String colonStmt = """
				class ColonStmt {
					void run() {}
					int status(String message) {
						switch (message) {
							case "busy":
								return 429;
							case "unsupported":
								throw new IllegalStateException();
							case "work":
								run();
								break;
							case "multi":
								run();
								run();
								break;
							case "block": {
								run();
								break;
							}
							case "a":
							case "b":
								run();
								break;
							case null:
							default:
								break;
						}
						return 200;
					}
					void nullAndDefault(String message) {
						switch (message) {
							case null:
								run();
								break;
							default:
								run();
								break;
						}
					}
					void labeledBreak(int x) {
						outer: switch (x) {
							case 1:
								break outer;
							default:
						}
					}
				}
				""";
		String arrowOut = applyIdempotent(cleanUp, opts, colonStmt, "21");
		assertThat(arrowOut)
				.contains("switch (message)")
				.contains("switch (x)")
				.contains("case \"busy\" -> {")
				.contains("case \"unsupported\" -> throw new IllegalStateException();")
				.contains("case \"work\" -> run();")
				.containsPattern("case \"multi\" -> \\{\\s*run\\(\\);\\s*run\\(\\);\\s*\\}")
				.containsPattern("case \"block\" -> \\{\\s*run\\(\\);\\s*break;\\s*\\}")
				.contains("case \"a\", \"b\" -> run();")
				.contains("case null, default -> {")
				.contains("case null -> run();")
				.contains("default -> run();")
				.containsPattern("case 1 -> \\{\\s*break outer;\\s*\\}")
				.containsPattern("default -> \\{\\s*\\}");

		String preserved = """
				class PreservedSwitch {
					void run() {}
					void f(Object obj, String s, int x) {
						switch (x) {}
						switch (x) {
							case 1 -> run();
							default -> { /* keep */ }
						}
						switch (x) {
							case 1:
								run();
							case 2:
								run();
								break;
						}
						switch (s) {
							case "a":
							default:
								run();
								break;
						}
						switch (s) {
							case null:
							case "a":
								run();
								break;
							default:
								break;
						}
						switch (obj) {
							case String t:
								run();
								break;
							default:
								break;
						}
						switch (x) {
							case 1:
								int shared = 1;
								run();
								break;
							case 2:
								shared = 2;
								run();
								break;
						}
					}
				}
				""";
		assertThat(apply(cleanUp, opts, preserved, "21")).isEqualTo(preserved);
	}

	@Test
	void privateConstructorsAreInvocableViaReflection() throws Exception {
		for (Class<?> cls : List.of(AstCleanUpSupport.class, ExpressionCleanUps.class,
				ControlFlowCleanUps.class, ModernizationCleanUps.class)) {
			Constructor<?> ctor = cls.getDeclaredConstructor();
			assertThat(Modifier.isPrivate(ctor.getModifiers())).isTrue();
			ctor.setAccessible(true);
			assertThat(ctor.newInstance()).isNotNull();
		}
	}
}
