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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.InfixExpression.Operator;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.PatternInstanceofExpression;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.Statement;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.refactoring.CompilationUnitChange;
import org.eclipse.jdt.internal.ui.fix.AbstractCleanUp;
import org.eclipse.jdt.ui.cleanup.CleanUpContext;
import org.eclipse.jdt.ui.cleanup.CleanUpOptions;
import org.eclipse.jdt.ui.cleanup.CleanUpRequirements;
import org.eclipse.jdt.ui.cleanup.ICleanUp;
import org.eclipse.jdt.ui.cleanup.ICleanUpFix;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.TextEdit;

/**
 * Shared factory and pure-AST utilities for headless {@link ICleanUp} implementations whose
 * Eclipse counterparts live exclusively in {@code org.eclipse.jdt.ui}.
 */
final class AstCleanUpSupport {

	private static final Set<Integer> PASSIVE_LEAF_TYPES = Set.of(
			ASTNode.BOOLEAN_LITERAL, ASTNode.NUMBER_LITERAL, ASTNode.CHARACTER_LITERAL,
			ASTNode.STRING_LITERAL, ASTNode.NULL_LITERAL, ASTNode.TYPE_LITERAL,
			ASTNode.THIS_EXPRESSION, ASTNode.SIMPLE_NAME, ASTNode.QUALIFIED_NAME);

	private static final Set<PrefixExpression.Operator> PASSIVE_PREFIX_OPS = Set.of(
			PrefixExpression.Operator.NOT, PrefixExpression.Operator.PLUS,
			PrefixExpression.Operator.MINUS, PrefixExpression.Operator.COMPLEMENT);

	private static final Set<Operator> THROWING_INFIX_OPS = Set.of(Operator.DIVIDE, Operator.REMAINDER);

	private static final Set<String> INTEGRAL_TYPES = Set.of(
			"byte", "short", "int", "long", "char",
			"java.lang.Byte", "java.lang.Short", "java.lang.Integer",
			"java.lang.Long", "java.lang.Character");

	private static final Set<String> BOXED_WRAPPER_TYPES = Set.of(
			"java.lang.Boolean", "java.lang.Byte", "java.lang.Short", "java.lang.Character",
			"java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double");

	private static final Set<Integer> LITERAL_LEAF_TYPES = Set.of(
			ASTNode.BOOLEAN_LITERAL, ASTNode.NUMBER_LITERAL, ASTNode.CHARACTER_LITERAL,
			ASTNode.STRING_LITERAL, ASTNode.NULL_LITERAL, ASTNode.TYPE_LITERAL,
			ASTNode.THIS_EXPRESSION);

	private static final Set<Integer> TRANSFER_STATEMENT_TYPES = Set.of(
			ASTNode.RETURN_STATEMENT, ASTNode.THROW_STATEMENT,
			ASTNode.BREAK_STATEMENT, ASTNode.CONTINUE_STATEMENT);

	private static final Set<Integer> UNARY_PARENS_TYPES = Set.of(
			ASTNode.INFIX_EXPRESSION, ASTNode.CONDITIONAL_EXPRESSION,
			ASTNode.INSTANCEOF_EXPRESSION, ASTNode.ASSIGNMENT, ASTNode.CAST_EXPRESSION);

	private static final Set<Integer> WRAP_PARENT_TYPES = Set.of(
			ASTNode.INFIX_EXPRESSION, ASTNode.PREFIX_EXPRESSION,
			ASTNode.CAST_EXPRESSION, ASTNode.CONDITIONAL_EXPRESSION);

	static final Map<Operator, Integer> INFIX_PRECEDENCE = Map.ofEntries(
			Map.entry(Operator.TIMES, 12), Map.entry(Operator.DIVIDE, 12), Map.entry(Operator.REMAINDER, 12),
			Map.entry(Operator.PLUS, 11), Map.entry(Operator.MINUS, 11),
			Map.entry(Operator.LEFT_SHIFT, 10), Map.entry(Operator.RIGHT_SHIFT_SIGNED, 10),
			Map.entry(Operator.RIGHT_SHIFT_UNSIGNED, 10),
			Map.entry(Operator.LESS, 9), Map.entry(Operator.GREATER, 9),
			Map.entry(Operator.LESS_EQUALS, 9), Map.entry(Operator.GREATER_EQUALS, 9),
			Map.entry(Operator.EQUALS, 8), Map.entry(Operator.NOT_EQUALS, 8),
			Map.entry(Operator.AND, 7),
			Map.entry(Operator.XOR, 6),
			Map.entry(Operator.OR, 5),
			Map.entry(Operator.CONDITIONAL_AND, 4),
			Map.entry(Operator.CONDITIONAL_OR, 3));

	static final Map<Operator, Operator> INVERTED_COMPARISONS = Map.of(
			Operator.EQUALS, Operator.NOT_EQUALS,
			Operator.NOT_EQUALS, Operator.EQUALS,
			Operator.LESS, Operator.GREATER_EQUALS,
			Operator.LESS_EQUALS, Operator.GREATER,
			Operator.GREATER, Operator.LESS_EQUALS,
			Operator.GREATER_EQUALS, Operator.LESS);

	private AstCleanUpSupport() {}

	static ICleanUp rewriteCleanUp(String name, String optionKey, BiConsumer<CompilationUnit, RewriteContext> action) {
		return rewriteCleanUp(name, opts -> opts.isEnabled(optionKey), action);
	}

	static ICleanUp rewriteCleanUp(String name, Predicate<CleanUpOptions> enabled,
			BiConsumer<CompilationUnit, RewriteContext> action) {
		return new AstRewriteCleanUp(name, enabled, action);
	}

	static final class RewriteContext {
		final CompilationUnit unit;
		final AST ast;
		final ASTRewrite rewrite;
		private final Set<String> addedImports = new HashSet<>();

		RewriteContext(CompilationUnit unit, ASTRewrite rewrite) {
			this.unit = unit;
			this.ast = unit.getAST();
			this.rewrite = rewrite;
		}

		@SuppressWarnings("unchecked")
		<T extends ASTNode> T copy(T node) {
			return (T) rewrite.createCopyTarget(node);
		}

		/** Adds {@code import fqn;} when unambiguous and returns the qualifier name to use in code. */
		@SuppressWarnings("unchecked")
		String addImport(String fqn) {
			int dot = fqn.lastIndexOf('.');
			String pkg = fqn.substring(0, dot);
			String simple = fqn.substring(dot + 1);
			if (addedImports.contains(fqn)) {
				return simple;
			}
			for (ImportDeclaration decl : (List<ImportDeclaration>) unit.imports()) {
				if (decl.isStatic() || Modifier.isModule(decl.getModifiers())) {
					continue;
				}
				String existing = decl.getName().getFullyQualifiedName();
				if (decl.isOnDemand() ? existing.equals(pkg) : existing.equals(fqn)) {
					return simple;
				}
				if (!decl.isOnDemand() && existing.endsWith("." + simple)) {
					return fqn;
				}
			}
			ImportDeclaration imp = ast.newImportDeclaration();
			imp.setName(ast.newName(fqn));
			rewrite.getListRewrite(unit, CompilationUnit.IMPORTS_PROPERTY).insertLast(imp, null);
			addedImports.add(fqn);
			return simple;
		}
	}

	private static final class AstRewriteCleanUp extends AbstractCleanUp {
		private final String name;
		private final Predicate<CleanUpOptions> enabled;
		private final BiConsumer<CompilationUnit, RewriteContext> action;
		private CleanUpOptions options;

		AstRewriteCleanUp(String name, Predicate<CleanUpOptions> enabled,
				BiConsumer<CompilationUnit, RewriteContext> action) {
			this.name = name;
			this.enabled = enabled;
			this.action = action;
		}

		@Override
		public void setOptions(CleanUpOptions options) {
			this.options = options;
		}

		@Override
		public CleanUpRequirements getRequirements() {
			return new CleanUpRequirements(enabled.test(options), false, false, null);
		}

		@Override
		public ICleanUpFix createFix(CleanUpContext context) {
			if (!enabled.test(options)) {
				return null;
			}
			CompilationUnit ast = context.getAST();
			ICompilationUnit unit = context.getCompilationUnit();
			ASTRewrite rewrite = ASTRewrite.create(ast.getAST());
			action.accept(ast, new RewriteContext(ast, rewrite));
			return monitor -> {
				Document doc = new Document(unit.getSource());
				TextEdit edit = rewrite.rewriteAST(doc, unit.getOptions(true));
				if (!edit.hasChildren()) {
					return null;
				}
				CompilationUnitChange change = new CompilationUnitChange(name, unit);
				change.setEdit(edit);
				return change;
			};
		}
	}

	static Expression unwrap(Expression expr) {
		Expression current = expr;
		while (current instanceof ParenthesizedExpression parens) {
			current = parens.getExpression();
		}
		return current;
	}

	static boolean sameExpr(Expression a, Expression b) {
		return unwrap(a).subtreeMatch(new ASTMatcher(), unwrap(b));
	}

	static boolean isBoolean(Expression expr) {
		return isType(expr, "boolean");
	}

	static boolean isType(Expression expr, String qualifiedName) {
		return expr != null && hasQualifiedName(expr.resolveTypeBinding(), qualifiedName);
	}

	static String erasedName(ITypeBinding binding) {
		return binding == null ? "" : binding.getErasure().getQualifiedName();
	}

	static boolean hasQualifiedName(ITypeBinding binding, String qualifiedName) {
		return qualifiedName.equals(erasedName(binding));
	}

	static boolean isSubType(Expression expr, String targetQualifiedName) {
		return expr != null && isSubType(expr.resolveTypeBinding(), targetQualifiedName);
	}

	static boolean isSubType(ITypeBinding binding, String targetQualifiedName) {
		return findSuperType(binding, targetQualifiedName) != null;
	}

	static ITypeBinding findSuperType(ITypeBinding binding, String targetQualifiedName) {
		if (binding == null) {
			return null;
		}
		if (targetQualifiedName.equals(binding.getErasure().getQualifiedName())) {
			return binding;
		}
		ITypeBinding fromSuper = findSuperType(binding.getSuperclass(), targetQualifiedName);
		if (fromSuper != null) {
			return fromSuper;
		}
		for (ITypeBinding iface : binding.getInterfaces()) {
			ITypeBinding found = findSuperType(iface, targetQualifiedName);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	static boolean isIntegral(Expression expr) {
		return INTEGRAL_TYPES.contains(erasedName(expr.resolveTypeBinding()));
	}

	static boolean isBoxedWrapper(Expression expr) {
		return BOXED_WRAPPER_TYPES.contains(erasedName(expr.resolveTypeBinding()));
	}

	static boolean containsPattern(ASTNode root) {
		boolean[] found = {false};
		root.accept(new ASTVisitor() {
			@Override
			public void endVisit(PatternInstanceofExpression node) {
				found[0] = true;
			}
		});
		return found[0];
	}

	static MethodInvocation asCall(ASTNode node, String name, int argCount) {
		return node instanceof MethodInvocation call
				&& name.equals(call.getName().getIdentifier())
				&& call.arguments().size() == argCount
						? call
						: null;
	}

	static InfixExpression asBinary(Expression expr, Operator op) {
		return unwrap(expr) instanceof InfixExpression infix
				&& infix.getOperator() == op
				&& infix.extendedOperands().isEmpty()
						? infix
						: null;
	}

	static Expression negatedOperand(Expression expr) {
		return unwrap(expr) instanceof PrefixExpression prefix
				&& prefix.getOperator() == PrefixExpression.Operator.NOT
						? unwrap(prefix.getOperand())
						: null;
	}

	static boolean isPassiveBoolean(Expression expr) {
		return isBoolean(expr) && isPassive(expr);
	}

	@SuppressWarnings("unchecked")
	static MethodInvocation newCall(AST ast, Expression receiver, String name, Expression... args) {
		MethodInvocation call = ast.newMethodInvocation();
		call.setExpression(receiver);
		call.setName(ast.newSimpleName(name));
		for (Expression arg : args) {
			call.arguments().add(arg);
		}
		return call;
	}

	static VariableDeclarationFragment singleFragment(Statement stmt) {
		if (stmt instanceof VariableDeclarationStatement decl && decl.fragments().size() == 1) {
			return (VariableDeclarationFragment) decl.fragments().get(0);
		}
		return null;
	}

	static List<SimpleName> findNames(ASTNode scope, String identifier) {
		List<SimpleName> found = new ArrayList<>();
		scope.accept(new ASTVisitor() {
			@Override
			public void endVisit(SimpleName node) {
				if (identifier.equals(node.getIdentifier())) {
					found.add(node);
				}
			}
		});
		return found;
	}

	@SuppressWarnings("unchecked")
	static boolean isPassive(Expression expr) {
		Expression e = unwrap(expr);
		if (PASSIVE_LEAF_TYPES.contains(e.getNodeType())) {
			return true;
		}
		if (e instanceof FieldAccess access) {
			return isPassive(access.getExpression());
		}
		if (e instanceof PrefixExpression prefix) {
			return PASSIVE_PREFIX_OPS.contains(prefix.getOperator()) && isPassive(prefix.getOperand());
		}
		if (e instanceof InfixExpression infix && !THROWING_INFIX_OPS.contains(infix.getOperator())) {
			return isPassive(infix.getLeftOperand())
					&& isPassive(infix.getRightOperand())
					&& ((List<Expression>) infix.extendedOperands()).stream().allMatch(AstCleanUpSupport::isPassive);
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	static boolean isStrictlyPassive(Expression expr) {
		Expression e = unwrap(expr);
		if (LITERAL_LEAF_TYPES.contains(e.getNodeType())) {
			return true;
		}
		if (e instanceof SimpleName name) {
			return name.resolveBinding() instanceof IVariableBinding vb
					&& !Modifier.isVolatile(vb.getModifiers())
					&& !isBoxedWrapper(e);
		}
		if (e instanceof FieldAccess access && access.getExpression() instanceof ThisExpression) {
			IVariableBinding vb = access.resolveFieldBinding();
			return vb != null && !Modifier.isVolatile(vb.getModifiers()) && !isBoxedWrapper(e);
		}
		if (e instanceof PrefixExpression prefix) {
			return PASSIVE_PREFIX_OPS.contains(prefix.getOperator()) && isStrictlyPassive(prefix.getOperand());
		}
		if (e instanceof InfixExpression infix && !THROWING_INFIX_OPS.contains(infix.getOperator())) {
			return isStrictlyPassive(infix.getLeftOperand())
					&& isStrictlyPassive(infix.getRightOperand())
					&& ((List<Expression>) infix.extendedOperands()).stream().allMatch(AstCleanUpSupport::isStrictlyPassive);
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	static boolean endsWithTransfer(Statement stmt) {
		if (TRANSFER_STATEMENT_TYPES.contains(stmt.getNodeType())) {
			return true;
		}
		if (stmt instanceof Block block) {
			List<Statement> stmts = block.statements();
			return !stmts.isEmpty() && endsWithTransfer(stmts.get(stmts.size() - 1));
		}
		return false;
	}

	static Expression wrapInParens(AST ast, Expression expr) {
		ParenthesizedExpression parens = ast.newParenthesizedExpression();
		parens.setExpression(expr);
		return parens;
	}

	static InfixExpression invertComparison(RewriteContext ctx, InfixExpression infix) {
		Operator inverted = INVERTED_COMPARISONS.get(infix.getOperator());
		if (inverted == null) {
			return null;
		}
		boolean equality = inverted == Operator.EQUALS || inverted == Operator.NOT_EQUALS;
		if (!equality && (!isIntegral(infix.getLeftOperand()) || !isIntegral(infix.getRightOperand()))) {
			return null;
		}
		InfixExpression replacement = ctx.ast.newInfixExpression();
		replacement.setOperator(inverted);
		replacement.setLeftOperand(ctx.copy(infix.getLeftOperand()));
		replacement.setRightOperand(ctx.copy(infix.getRightOperand()));
		return replacement;
	}

	static Expression negate(RewriteContext ctx, Expression expr) {
		Expression inner = unwrap(expr);
		Expression negated = negatedOperand(inner);
		if (negated != null) {
			return ctx.copy(negated);
		}
		if (inner instanceof InfixExpression infix) {
			InfixExpression inverted = invertComparison(ctx, infix);
			if (inverted != null) {
				return inverted;
			}
		}
		PrefixExpression not = ctx.ast.newPrefixExpression();
		not.setOperator(PrefixExpression.Operator.NOT);
		Expression operand = ctx.copy(inner);
		not.setOperand(UNARY_PARENS_TYPES.contains(inner.getNodeType()) ? wrapInParens(ctx.ast, operand) : operand);
		return not;
	}

	static Expression wrapForParent(AST ast, ASTNode original, Expression replacement) {
		return WRAP_PARENT_TYPES.contains(original.getParent().getNodeType())
				? wrapInParens(ast, replacement)
				: replacement;
	}
}
