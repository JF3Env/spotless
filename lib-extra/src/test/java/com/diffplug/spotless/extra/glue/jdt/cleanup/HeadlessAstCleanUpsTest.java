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
					boolean f(boolean a, boolean b, boolean c, int x, int y, double d, float f) {
						int n = -(-x);
						boolean r1 = !(a && !b && c);
						boolean r2 = !(a || b);
						boolean r3 = !(x < y);
						boolean r4 = !(x == y);
						boolean r5 = !(!a);
						boolean r6 = !(d == 1.0) && !(d != 2.0);
						boolean r7 = !(unknown < 1);
						boolean r8 = !((x < y) && (d < 1.0));
						return n == 0 && r1 && r2 && r3 && r4 && r5 && r6 && r7 && r8;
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
				.contains("unknown >= 1")
				.contains("x >= y || !(d < 1.0)");

		assertUnchanged(ExpressionCleanUps.pushDownNegation(), opts,
				"class Demo { boolean f(boolean a, boolean b, double d, float f) { return !(d < 1) && !(1 < d) && !(f <= 2.0f) && !(a & b) && !a; } }");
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

		assertUnchanged(ExpressionCleanUps.operandFactorization(), factOpts,
				"class Demo { boolean side() { return true; } boolean f(boolean a, boolean b, boolean c, boolean d) { return ((a && b) || (c && d)) && ((side() && b) || (side() && c)); } }");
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
				"class Demo { int f(int x, boolean a, boolean b, boolean c, boolean d) { if (x == 1) { return 9; } else if (x == 2) { return 9; } else { return 0; } } int g(boolean a, boolean b, boolean c, boolean d) { if (a ? b : c) { return 7; } else if (d) { return 7; } if (a) { if (b) { return 1; } else if (c) { return 1; } } return 0; } }");
		assertThat(mergeOut).contains("x == 1 || x == 2")
				.contains("else { return 0; }")
				.contains("(a ? b : c) || d")
				.contains("if (b || c)");
		// Three-way else-if chain exercises returning false after merging the first two branches.
		String threeWay = apply(ControlFlowCleanUps.mergeConditionalBlocks(), mergeOpts,
				"class Demo { int f(int x) { if (x == 1) { return 9; } else if (x == 2) { return 9; } else if (x == 3) { return 9; } else { return 0; } } }");
		assertThat(threeWay).contains("if (x == 1 || x == 2)").contains("else if (x == 3)").contains("else { return 0; }");
		assertUnchanged(ControlFlowCleanUps.mergeConditionalBlocks(), mergeOpts,
				"class Demo { int f(boolean a, boolean b) { if (a) { return 1; } else if (b) { return 2; } return 0; } }");

		Map<String, String> pullOpts = Map.of("cleanup.pull_up_assignment", "true");
		String pullOut = applyIdempotent(ControlFlowCleanUps.pullUpAssignment(), pullOpts,
				"class Demo { static int c() { return 5; } int f() { int x = 0; boolean flag = false; if ((x = c()) > 3) { if (flag = true) { return x; } } return 0; } }");
		assertThat(pullOut).contains("x = c();").contains("if (x > 3)").contains("flag = true;").contains("if (flag)");
		assertUnchanged(ControlFlowCleanUps.pullUpAssignment(), pullOpts,
				"class Demo { int x; void f(boolean a) { int y = 0; if (a) if (a = false) f(a); if ((y += 1) > 0) {} if ((this.x = 1) > 0) {} if (y > 0) {} } }");
	}

	// --- ModernizationCleanUps ---

	@Test
	void useStringIsBlankAndMapCleanUps() {
		Map<String, String> blankOpts = Map.of("cleanup.use_string_is_blank", "true");
		String blankOut = applyIdempotent(ModernizationCleanUps.useStringIsBlank(), blankOpts,
				"class Demo { boolean f(String a, String b) { return a.trim().isEmpty() || b.strip().isEmpty(); } }", "11");
		assertThat(blankOut).contains("a.isBlank() || b.isBlank()");
		assertUnchanged(ModernizationCleanUps.useStringIsBlank(), blankOpts,
				"class Demo { String trim() { return \"\"; } boolean f(String s, StringBuilder sb) { return s.isEmpty() || s.toLowerCase().isEmpty() || trim().isEmpty() || unknown.trim().isEmpty() || sb.toString().isEmpty() || s.trim(1).isEmpty() || s.isEmpty(1); } }");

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
				"import java.util.HashMap; import java.util.Map; class Demo { Map<String, Integer> f(Map<String, Integer> src) { Map<String, Integer> copy = new HashMap<>(); copy.putAll(src); return copy; } }");
		assertThat(cloneOut).contains("new HashMap<>(src)").doesNotContain("putAll");
		assertUnchanged(ModernizationCleanUps.mapCloning(), cloneOpts, """
				import java.util.ArrayList;
				import java.util.HashMap;
				import java.util.List;
				import java.util.Map;
				class Demo {
					static class CustomMap extends HashMap<String, String> {}
					void f(Map<String, String> src, Map<String, String> other) {
						int x = 1;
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
					int f(Integer a, Boolean flag) {
						int b = a.intValue();
						int c;
						c = a.intValue();
						int s1 = a.intValue() + 1;
						int s2 = 1 + a.intValue();
						while (flag.booleanValue()) { break; }
						if (flag.booleanValue()) { return !Boolean.FALSE.booleanValue() ? b + c + s1 + s2 : 0; }
						return ret(a, true);
					}
				}
				""");
		assertThat(unboxOut).contains("return n;").contains("int b = a;").contains("c = a;")
				.contains("a + 1").contains("1 + a").contains("while (flag)").contains("if (flag)").contains("!Boolean.FALSE ?");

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
					boolean f(Integer a, Integer b, Boolean flag) {
						g(a.intValue());
						Object o = a.intValue();
						Object o2; o2 = a.intValue();
						int x = a.intValue(1);
						int h = a.hashCode();
						long y = a.longValue();
						int w = a.intValue() + 1 + 2;
						int u = a.intValue() + unknown;
						int neg = -a.intValue();
						consume(flag.booleanValue());
						flag.booleanValue();
						boolean eq2 = b == a.intValue();
						return (a.intValue() == b) && eq2;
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
						result = prime * result + this.count;
						result = prime * result + (active ? 1231 : 1237);
						result = prime * result + Float.floatToIntBits(ratio);
						return result;
					}
				}
				class OneField {
					int a;
					@Override public int hashCode() {
						final int prime = 31;
						int result = 1;
						result = prime * result + a;
						return result;
					}
				}
				""");
		assertThat(hashOut).containsOnlyOnce("import java.util.Objects;")
				.contains("return Objects.hash(name, this.count, active, ratio);")
				.contains("return Objects.hash(a);");

		assertUnchanged(ModernizationCleanUps.objectsHash(), hashOpts, """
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
						for (String s : list) { if (sb1.length() > 0) { sb1.append(","); } sb1.append(s); }
						String r1 = sb1.toString();
						StringBuilder sb2 = new StringBuilder();
						for (String s : arr) { if (!sb2.isEmpty()) sb2.append("-"); sb2.append(s); }
						String r2 = sb2.toString();
						StringBuilder sb3 = new StringBuilder();
						for (String s : list) { if (sb3.length() != 0) sb3.append(";"); sb3.append(s); }
						return r1 + r2 + sb3.toString();
					}
				}
				""");
		assertThat(joinOut).contains("String.join(\",\", list)")
				.contains("String.join(\"-\", arr)")
				.contains("String.join(\";\", list)")
				.doesNotContain("StringBuilder")
				.doesNotContain("for (String s");
		assertUnchanged(ModernizationCleanUps.stringJoin(), joinOpts, """
				import java.util.List;
				class Demo {
					static class MySb { int length() { return 0; } void append(String s) {} }
					void twoStmts(List<String> list) {
						StringBuilder sb = new StringBuilder();
						for (String s : list) { if (sb.length() > 0) sb.append(","); sb.append(s); }
					}
					void f(List<String> list, List raw, List<Integer> ints, String[][] mat, int[] primArr, String notIter, StringBuilder other) {
						StringBuilder b1 = new StringBuilder(10); for (String s : list) { if (b1.length() > 0) b1.append(","); b1.append(s); } String r1 = b1.toString();
						MySb b2 = new MySb(); for (String s : list) { if (b2.length() > 0) b2.append(","); b2.append(s); } String r2 = b2.toString();
						StringBuilder b3 = new StringBuilder(); int sep = 0; String r3 = b3.toString();
						StringBuilder b4 = new StringBuilder(); for (String s : list) b4.append(s); String r4 = b4.toString();
						StringBuilder b5 = new StringBuilder(); for (String s : list) { b5.append(s); } String r5 = b5.toString();
						StringBuilder b5b = new StringBuilder(); for (String s : list) { if (b5b.length() > 0) b5b.append(","); b5b.append(s); sep++; } String r5b = b5b.toString();
						StringBuilder b6 = new StringBuilder(); for (String s : list) { sep++; b6.append(s); } String r6 = b6.toString();
						StringBuilder b7 = new StringBuilder(); for (String s : list) { if (b7.length() > 0) b7.append(","); else sep++; b7.append(s); } String r7 = b7.toString();
						StringBuilder b8 = new StringBuilder(); for (String s : list) { if (b8.length() == 0) b8.append(","); b8.append(s); } String r8 = b8.toString();
						StringBuilder b9 = new StringBuilder(); for (String s : list) { if (b9.capacity() > 0) b9.append(","); b9.append(s); } String r9 = b9.toString();
						StringBuilder b10 = new StringBuilder(); for (String s : list) { if (other.length() > 0) b10.append(","); b10.append(s); } String r10 = b10.toString();
						StringBuilder b11 = new StringBuilder(); for (String s : list) { if (b11.length() > 1) b11.append(","); b11.append(s); } String r11 = b11.toString();
						StringBuilder b12 = new StringBuilder(); for (String s : list) { if (!other.isEmpty()) b12.append(","); b12.append(s); } String r12 = b12.toString();
						StringBuilder b13 = new StringBuilder(); for (String s : list) { if (!b13.toString().isEmpty()) b13.append(","); b13.append(s); } String r13 = b13.toString();
						StringBuilder b14 = new StringBuilder(); for (String s : list) { if (b14.length() > 0) { int k = 0; } b14.append(s); } String r14 = b14.toString();
						StringBuilder b15 = new StringBuilder(); for (String s : list) { if (b15.length() > 0) other.append(","); b15.append(s); } String r15 = b15.toString();
						StringBuilder b16 = new StringBuilder(); for (String s : list) { if (b16.length() > 0) b16.append(","); b16.append("x"); } String r16 = b16.toString();
						StringBuilder b17 = new StringBuilder(); for (String s : list) { if (b17.length() > 0) b17.append(1); b17.append(s); } String r17 = b17.toString();
						StringBuilder b18 = new StringBuilder(); for (String s : unknown) { if (b18.length() > 0) b18.append(","); b18.append(s); } String r18 = b18.toString();
						StringBuilder b19 = new StringBuilder(); for (String[] s : mat) { if (b19.length() > 0) b19.append(","); b19.append(s); } String r19 = b19.toString();
						StringBuilder b20 = new StringBuilder(); for (int s : primArr) { if (b20.length() > 0) b20.append(","); b20.append(s); } String r20 = b20.toString();
						StringBuilder b21 = new StringBuilder(); for (Object s : raw) { if (b21.length() > 0) b21.append(","); b21.append(s); } String r21 = b21.toString();
						StringBuilder b22 = new StringBuilder(); for (Integer s : ints) { if (b22.length() > 0) b22.append(","); b22.append(s); } String r22 = b22.toString();
						StringBuilder b23 = new StringBuilder(); for (String s : notIter) { if (b23.length() > 0) b23.append(","); b23.append(s); } String r23 = b23.toString();
						StringBuilder b24 = new StringBuilder(); for (String s : list) { if (b24.length() > 0) b24.append(","); b24.append(s); } String r24 = b24.toString() + b24.toString();
						StringBuilder b25 = new StringBuilder(); for (String s : list) { if (b25.length() > 0) b25.append(","); b25.append(s); } int r25 = b25.length();
						StringBuilder toString = new StringBuilder(); for (String s : list) { if (toString.length() > 0) toString.append(","); toString.append(s); } String r26 = other.toString();
						StringBuilder b27 = new StringBuilder(); for (String s : list) { if (b27.length() > 0) b27.append(","); b27.append(s); } String r27 = b27.toString(); b27.append("tail");
					}
				}
				""");
	}

	@Test
	void stringBuilderCleanUp() {
		Map<String, String> sbOpts = Map.of("cleanup.stringbuilder", "true");
		String sbOut = applyIdempotent(ModernizationCleanUps.stringBuilder(), sbOpts, """
				class Demo {
					String s;
					String join(String a, String b) {
						String s = "";
						s += a;
						s += b;
						String t = "[";
						t += s;
						t += "]";
						String u = a;
						u += b;
						u += "!";
						String copy = "";
						copy = u;
						return this.s + t + copy;
					}
				}
				""");
		assertThat(sbOut).contains("StringBuilder s = new StringBuilder();")
				.contains("s.append(a);")
				.contains("s.append(b);")
				.contains("StringBuilder t = new StringBuilder(\"[\");")
				.contains("StringBuilder u = new StringBuilder().append(a);")
				.contains("copy = u.toString();")
				.contains("return this.s + t.toString() + copy;");
		assertUnchanged(ModernizationCleanUps.stringBuilder(), sbOpts, """
				class Demo {
					void noop() {}
					void twoStmts(String a) { String s0 = ""; s0 += a; }
					void endOfBlock(String a, String b) { String s4 = ""; s4 += a; s4 += b; }
					void negatives(String a, String b) {
						String s1; s1 += a; s1 += b; int x1 = s1.length();
						String s2 = null; s2 += a; s2 += b; int x2 = s2.length();
						int n = 0; n += 1; n += 2; int rn = n;
						String s3 = ""; s3 += a; int x = s3.length();
						String s5 = ""; s5 += a; s5 += b; s5 = "z"; int y = s5.length();
						String s6 = ""; s6 += a; a += b; int z = s6.length();
						String s7 = ""; s7 += a; s7 = b; int w = s7.length();
						String s8 = ""; s8 += a; noop(); int q = s8.length();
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
					{ inInit = 1; }
					Demo() { inCtor = 1; int k = inCtor; }
					class Inner { void f() { inInner = 1; } }
					void a() {
						Runnable r = new Runnable() { public void run() { inAnon = 1; } };
						Runnable lam = () -> { inLambda = 1; };
						int u = unknownVar;
						pub = 1; m1 = 1; withInit = 1; inOtherField = 1;
						inInit = 2; inInner = 2; inAnon = 2; inLambda = 2;
						Demo.this.qualThis = 1;
						annotated = 1; shared = 1; multi = 1; stateful = stateful + 1;
						int b = readFirst;
						compound += 1;
						int c = 0; c = rhsFirst;
						if ((inExpr = 1) > 0) {}
						if (true) { inBlock = 1; }
						System.out.println(pub + m1 + withInit + inOtherField + inInit + inInner + inAnon + inLambda + Demo.this.qualThis + annotated + shared + multi + stateful + u + b + c);
					}
					void b(Demo d) { multi = 2; this.otherAccess = 1; this.otherFieldAccess = 1; System.out.println(multi + d.otherAccess + (d).otherFieldAccess); }
				}
				""");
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
