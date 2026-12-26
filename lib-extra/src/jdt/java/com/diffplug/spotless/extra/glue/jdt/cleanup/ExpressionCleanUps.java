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

import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.INFIX_PRECEDENCE;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.asBinary;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isBoolean;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isPassive;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isPassiveBoolean;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isType;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.negate;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.negatedOperand;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.newCall;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.rewriteCleanUp;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.sameExpr;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.unwrap;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.wrapForParent;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.wrapInParens;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CHECK_SIGN_OF_BITWISE_OPERATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.EXPRESSIONS_USE_PARENTHESES;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_ALWAYS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.EXPRESSIONS_USE_PARENTHESES_NEVER;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.INVERT_EQUALS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.NUMBER_SUFFIX;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.OPERAND_FACTORIZATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PUSH_DOWN_NEGATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.STRICTLY_EQUAL_OR_DIFFERENT;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.TERNARY_OPERATOR;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.USE_LAZY_LOGICAL_OPERATOR;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.ArrayAccess;
import org.eclipse.jdt.core.dom.AssertStatement;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.ConditionalExpression;
import org.eclipse.jdt.core.dom.ConstructorInvocation;
import org.eclipse.jdt.core.dom.DoStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.InfixExpression.Operator;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.NumberLiteral;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.StructuralPropertyDescriptor;
import org.eclipse.jdt.core.dom.SuperConstructorInvocation;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;
import org.eclipse.jdt.core.dom.SwitchExpression;
import org.eclipse.jdt.core.dom.SwitchStatement;
import org.eclipse.jdt.core.dom.TextBlock;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.ThrowStatement;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.WhileStatement;
import org.eclipse.jdt.ui.cleanup.ICleanUp;

/**
 * Headless implementations of Eclipse's expression and boolean cleanups: number suffix,
 * parentheses, lazy logical operators, push-down negation, boolean equality/XOR, ternary
 * operator, and operand factorization.
 */
final class ExpressionCleanUps {

	private static final Set<StructuralPropertyDescriptor> SAFE_UNWRAP_LOCATIONS = Set.of(
			ParenthesizedExpression.EXPRESSION_PROPERTY,
			ReturnStatement.EXPRESSION_PROPERTY,
			IfStatement.EXPRESSION_PROPERTY,
			WhileStatement.EXPRESSION_PROPERTY,
			DoStatement.EXPRESSION_PROPERTY,
			SwitchStatement.EXPRESSION_PROPERTY,
			SwitchExpression.EXPRESSION_PROPERTY,
			ForStatement.EXPRESSION_PROPERTY,
			ThrowStatement.EXPRESSION_PROPERTY,
			AssertStatement.EXPRESSION_PROPERTY,
			VariableDeclarationFragment.INITIALIZER_PROPERTY,
			Assignment.RIGHT_HAND_SIDE_PROPERTY,
			ArrayAccess.INDEX_PROPERTY,
			MethodInvocation.ARGUMENTS_PROPERTY,
			ClassInstanceCreation.ARGUMENTS_PROPERTY,
			SuperMethodInvocation.ARGUMENTS_PROPERTY,
			ConstructorInvocation.ARGUMENTS_PROPERTY,
			SuperConstructorInvocation.ARGUMENTS_PROPERTY);

	private static final Set<Integer> ATOMIC_EXPR_TYPES = Set.of(
			ASTNode.BOOLEAN_LITERAL, ASTNode.NUMBER_LITERAL, ASTNode.CHARACTER_LITERAL,
			ASTNode.STRING_LITERAL, ASTNode.NULL_LITERAL, ASTNode.TYPE_LITERAL,
			ASTNode.THIS_EXPRESSION, ASTNode.SIMPLE_NAME, ASTNode.QUALIFIED_NAME,
			ASTNode.FIELD_ACCESS, ASTNode.METHOD_INVOCATION, ASTNode.ARRAY_ACCESS);

	private static final Set<Operator> ASSOCIATIVE_OPS = Set.of(
			Operator.PLUS, Operator.TIMES, Operator.AND, Operator.OR, Operator.XOR,
			Operator.CONDITIONAL_AND, Operator.CONDITIONAL_OR);

	private ExpressionCleanUps() {}

	static ICleanUp numberSuffix() {
		return rewriteCleanUp("Use uppercase long literal suffix", NUMBER_SUFFIX, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(NumberLiteral node) {
				String token = node.getToken();
				if (token.endsWith("l")) {
					ctx.rewrite.replace(node, ctx.ast.newNumberLiteral(token.substring(0, token.length() - 1) + "L"), null);
				}
			}
		}));
	}

	static ICleanUp alwaysParentheses() {
		return rewriteCleanUp("Put expressions in parentheses",
				opts -> opts.isEnabled(EXPRESSIONS_USE_PARENTHESES) && opts.isEnabled(EXPRESSIONS_USE_PARENTHESES_ALWAYS),
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(InfixExpression node) {
						if (node.getParent() instanceof InfixExpression) {
							ctx.rewrite.replace(node, wrapInParens(ctx.ast, ctx.copy(node)), null);
						}
					}

					@Override
					public void endVisit(ConditionalExpression node) {
						Expression cond = node.getExpression();
						if (cond instanceof InfixExpression || cond.getNodeType() == ASTNode.INSTANCEOF_EXPRESSION) {
							ctx.rewrite.replace(cond, wrapInParens(ctx.ast, ctx.copy(cond)), null);
						}
					}
				}));
	}

	static ICleanUp neverParentheses() {
		return rewriteCleanUp("Remove unnecessary parentheses",
				opts -> opts.isEnabled(EXPRESSIONS_USE_PARENTHESES) && opts.isEnabled(EXPRESSIONS_USE_PARENTHESES_NEVER),
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(ParenthesizedExpression node) {
						if (canUnwrap(node)) {
							ctx.rewrite.replace(node, ctx.rewrite.createMoveTarget(node.getExpression()), null);
						}
					}
				}));
	}

	private static boolean canUnwrap(ParenthesizedExpression parens) {
		Expression inner = parens.getExpression();
		if (SAFE_UNWRAP_LOCATIONS.contains(parens.getLocationInParent())
				|| ATOMIC_EXPR_TYPES.contains(inner.getNodeType())) {
			return true;
		}
		if (inner instanceof InfixExpression innerInfix && parens.getParent() instanceof InfixExpression parentInfix) {
			int innerPrec = INFIX_PRECEDENCE.get(innerInfix.getOperator());
			int parentPrec = INFIX_PRECEDENCE.get(parentInfix.getOperator());
			return innerPrec > parentPrec
					|| (parens == parentInfix.getLeftOperand()
							&& innerInfix.getOperator().equals(parentInfix.getOperator())
							&& ASSOCIATIVE_OPS.contains(innerInfix.getOperator()));
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	static ICleanUp lazyLogicalOperator() {
		return rewriteCleanUp("Use lazy logical operator", USE_LAZY_LOGICAL_OPERATOR, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(InfixExpression node) {
				Operator op = node.getOperator();
				if (op != Operator.AND && op != Operator.OR) {
					return;
				}
				if (!isBoolean(node.getLeftOperand()) || !isPassiveBoolean(node.getRightOperand())
						|| !((List<Expression>) node.extendedOperands()).stream().allMatch(AstCleanUpSupport::isPassiveBoolean)) {
					return;
				}
				Operator lazy = op == Operator.AND ? Operator.CONDITIONAL_AND : Operator.CONDITIONAL_OR;
				ctx.rewrite.set(node, InfixExpression.OPERATOR_PROPERTY, lazy, null);
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp pushDownNegation() {
		return rewriteCleanUp("Push down negation", PUSH_DOWN_NEGATION, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(PrefixExpression node) {
				Expression inner = negatedOperand(node);
				Expression doubleNeg = negatedOperand(inner);
				if (doubleNeg != null) {
					ctx.rewrite.replace(node, ctx.copy(doubleNeg), null);
					return;
				}
				if (!(inner instanceof InfixExpression infix)) {
					return;
				}
				Operator op = infix.getOperator();
				if (op == Operator.CONDITIONAL_AND || op == Operator.CONDITIONAL_OR) {
					List<Expression> terms = new ArrayList<>();
					collectLogicalOperands(infix, op, terms);
					InfixExpression demorgan = ctx.ast.newInfixExpression();
					demorgan.setOperator(op == Operator.CONDITIONAL_AND ? Operator.CONDITIONAL_OR : Operator.CONDITIONAL_AND);
					demorgan.setLeftOperand(negate(ctx, terms.get(0)));
					demorgan.setRightOperand(negate(ctx, terms.get(1)));
					for (int i = 2; i < terms.size(); i++) {
						demorgan.extendedOperands().add(negate(ctx, terms.get(i)));
					}
					ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, demorgan), null);
					return;
				}
				InfixExpression inverted = AstCleanUpSupport.invertComparison(ctx, infix);
				if (inverted != null) {
					ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, inverted), null);
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	private static void collectLogicalOperands(Expression expr, Operator op, List<Expression> out) {
		Expression inner = unwrap(expr);
		if (inner instanceof InfixExpression infix && infix.getOperator() == op) {
			collectLogicalOperands(infix.getLeftOperand(), op, out);
			collectLogicalOperands(infix.getRightOperand(), op, out);
			for (Expression ext : (List<Expression>) infix.extendedOperands()) {
				collectLogicalOperands(ext, op, out);
			}
			return;
		}
		out.add(expr);
	}

	private record SignedExpr(boolean positive, Expression base) {
		static SignedExpr of(Expression expr) {
			Expression negated = negatedOperand(expr);
			return negated != null ? new SignedExpr(false, negated) : new SignedExpr(true, unwrap(expr));
		}
	}

	private record LogicalPair(Operator outer, Operator inner, InfixExpression left, InfixExpression right) {
		static LogicalPair match(InfixExpression node) {
			Operator outer = node.getOperator();
			if ((outer != Operator.CONDITIONAL_OR && outer != Operator.CONDITIONAL_AND)
					|| !node.extendedOperands().isEmpty()) {
				return null;
			}
			Operator inner = outer == Operator.CONDITIONAL_OR ? Operator.CONDITIONAL_AND : Operator.CONDITIONAL_OR;
			InfixExpression left = asBinary(node.getLeftOperand(), inner);
			InfixExpression right = asBinary(node.getRightOperand(), inner);
			return left != null && right != null ? new LogicalPair(outer, inner, left, right) : null;
		}
	}

	static ICleanUp strictlyEqualOrDifferent() {
		return rewriteCleanUp("Use '==' or '^' on booleans", STRICTLY_EQUAL_OR_DIFFERENT,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(InfixExpression node) {
						LogicalPair pair = LogicalPair.match(node);
						if (pair == null) {
							return;
						}
						SignedExpr l1 = SignedExpr.of(pair.left.getLeftOperand());
						SignedExpr l2 = SignedExpr.of(pair.left.getRightOperand());
						SignedExpr r1 = SignedExpr.of(pair.right.getLeftOperand());
						SignedExpr r2 = SignedExpr.of(pair.right.getRightOperand());
						if (!sameExpr(l1.base, r1.base)) {
							SignedExpr tmp = r1;
							r1 = r2;
							r2 = tmp;
						}
						if (!sameExpr(l1.base, r1.base) || !sameExpr(l2.base, r2.base)
								|| l1.positive == r1.positive || l2.positive == r2.positive
								|| !isPassiveBoolean(l1.base) || !isPassiveBoolean(l2.base)) {
							return;
						}
						boolean sameSign = l1.positive == l2.positive;
						boolean isEq = pair.outer == Operator.CONDITIONAL_OR ? sameSign : !sameSign;
						InfixExpression replacement = ctx.ast.newInfixExpression();
						replacement.setOperator(isEq ? Operator.EQUALS : Operator.XOR);
						replacement.setLeftOperand(ctx.copy(l1.base));
						replacement.setRightOperand(ctx.copy(l2.base));
						ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, replacement), null);
					}
				}));
	}

	static ICleanUp ternaryOperator() {
		return rewriteCleanUp("Replace boolean expression with ternary operator", TERNARY_OPERATOR,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(InfixExpression node) {
						LogicalPair pair = LogicalPair.match(node);
						if (pair == null || pair.outer != Operator.CONDITIONAL_OR) {
							return;
						}
						Expression[] leftOps = {pair.left.getLeftOperand(), pair.left.getRightOperand()};
						Expression[] rightOps = {pair.right.getLeftOperand(), pair.right.getRightOperand()};
						for (int i = 0; i < 2; i++) {
							SignedExpr a = SignedExpr.of(leftOps[i]);
							for (int j = 0; j < 2; j++) {
								SignedExpr b = SignedExpr.of(rightOps[j]);
								if (a.positive != b.positive && sameExpr(a.base, b.base) && isPassiveBoolean(a.base)) {
									Expression thenExpr = a.positive ? leftOps[1 - i] : rightOps[1 - j];
									Expression elseExpr = a.positive ? rightOps[1 - j] : leftOps[1 - i];
									ConditionalExpression ternary = ctx.ast.newConditionalExpression();
									ternary.setExpression(ctx.copy(a.base));
									ternary.setThenExpression(ctx.copy(unwrap(thenExpr)));
									ternary.setElseExpression(ctx.copy(unwrap(elseExpr)));
									ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, ternary), null);
									return;
								}
							}
						}
					}
				}));
	}

	static ICleanUp operandFactorization() {
		return rewriteCleanUp("Factorize operands", OPERAND_FACTORIZATION,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(InfixExpression node) {
						LogicalPair pair = LogicalPair.match(node);
						if (pair == null) {
							return;
						}
						Expression common = pair.left.getLeftOperand();
						if (!sameExpr(common, pair.right.getLeftOperand()) || !isPassiveBoolean(common)
								|| !isPassive(pair.left.getRightOperand()) || !isPassive(pair.right.getRightOperand())) {
							return;
						}
						InfixExpression combined = ctx.ast.newInfixExpression();
						combined.setOperator(pair.outer);
						combined.setLeftOperand(ctx.copy(pair.left.getRightOperand()));
						combined.setRightOperand(ctx.copy(pair.right.getRightOperand()));
						InfixExpression factored = ctx.ast.newInfixExpression();
						factored.setOperator(pair.inner);
						factored.setLeftOperand(ctx.copy(common));
						factored.setRightOperand(wrapInParens(ctx.ast, combined));
						ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, factored), null);
					}
				}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp bitwiseConditionalExpression() {
		return rewriteCleanUp("Use != 0 on non-negative bitwise mask", CHECK_SIGN_OF_BITWISE_OPERATION,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(InfixExpression node) {
						Operator op = node.getOperator();
						Expression bitSide;
						Expression zeroSide;
						if (op == Operator.GREATER) {
							bitSide = node.getLeftOperand();
							zeroSide = node.getRightOperand();
						} else if (op == Operator.LESS) {
							bitSide = node.getRightOperand();
							zeroSide = node.getLeftOperand();
						} else {
							return;
						}
						if (!isZeroLiteral(zeroSide) || !(unwrap(bitSide) instanceof InfixExpression bitwise)
								|| bitwise.getOperator() != Operator.AND) {
							return;
						}
						if (hasNonNegativeConstantOperand(bitwise)) {
							ctx.rewrite.set(node, InfixExpression.OPERATOR_PROPERTY, Operator.NOT_EQUALS, null);
						}
					}
				}));
	}

	private static boolean isZeroLiteral(Expression expr) {
		return unwrap(expr) instanceof NumberLiteral lit
				&& ("0".equals(lit.getToken()) || "0L".equalsIgnoreCase(lit.getToken()));
	}

	@SuppressWarnings("unchecked")
	private static boolean hasNonNegativeConstantOperand(InfixExpression bitwise) {
		if (isNonNegativeIntConstant(bitwise.getLeftOperand()) || isNonNegativeIntConstant(bitwise.getRightOperand())) {
			return true;
		}
		for (Expression ext : (List<Expression>) bitwise.extendedOperands()) {
			if (isNonNegativeIntConstant(ext)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isNonNegativeIntConstant(Expression expr) {
		Object val = expr.resolveConstantExpressionValue();
		return (val instanceof Integer || val instanceof Long || val instanceof Short || val instanceof Byte)
				&& ((Number) val).longValue() >= 0L;
	}

	static ICleanUp invertEquals() {
		return rewriteCleanUp("Avoid NullPointerException on equals()", INVERT_EQUALS,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(MethodInvocation node) {
						if (node.getExpression() == null || node.arguments().size() != 1) {
							return;
						}
						String methodName = node.getName().getIdentifier();
						boolean ignoreCase = "equalsIgnoreCase".equals(methodName);
						if (!ignoreCase && !"equals".equals(methodName)) {
							return;
						}
						Expression receiver = node.getExpression();
						Expression arg = (Expression) node.arguments().get(0);
						if (isGuaranteedNonNullConstant(receiver) || !canInvertEqualsTarget(node, receiver, arg, ignoreCase)) {
							return;
						}
						Expression unwrappedArg = unwrap(arg);
						Expression newReceiver = unwrappedArg instanceof InfixExpression
								? wrapInParens(ctx.ast, ctx.copy(unwrappedArg))
								: ctx.copy(unwrappedArg);
						ctx.rewrite.replace(node, newCall(ctx.ast, newReceiver, methodName, ctx.copy(unwrap(receiver))), null);
					}
				}));
	}

	private static boolean canInvertEqualsTarget(
			MethodInvocation call, Expression receiver, Expression arg, boolean ignoreCase) {
		Expression inner = unwrap(arg);
		if (inner instanceof StringLiteral || inner instanceof TextBlock) {
			return true;
		}
		if (inner instanceof ThisExpression) {
			return !ignoreCase && !isInsideEqualsMethod(call);
		}
		if (inner instanceof InfixExpression infix && isType(infix, "java.lang.String")) {
			return isPassive(receiver) && isPassive(inner);
		}
		if (isConstantVariable(inner)) {
			return !ignoreCase || isType(inner, "java.lang.String");
		}
		return false;
	}

	private static boolean isGuaranteedNonNullConstant(Expression expr) {
		Expression inner = unwrap(expr);
		return inner instanceof StringLiteral || inner instanceof TextBlock || inner instanceof ThisExpression
				|| inner instanceof InfixExpression || isConstantVariable(inner);
	}

	private static boolean isConstantVariable(Expression expr) {
		IVariableBinding binding = null;
		if (expr instanceof SimpleName sn && sn.resolveBinding() instanceof IVariableBinding vb) {
			binding = vb;
		} else if (expr instanceof QualifiedName qn && qn.resolveBinding() instanceof IVariableBinding vb) {
			binding = vb;
		} else if (expr instanceof FieldAccess fa) {
			binding = fa.resolveFieldBinding();
		}
		if (binding == null) {
			return false;
		}
		if (binding.isEnumConstant()) {
			return true;
		}
		return !binding.getType().isPrimitive()
				&& Modifier.isStatic(binding.getModifiers())
				&& binding.getConstantValue() != null;
	}

	private static boolean isInsideEqualsMethod(ASTNode node) {
		for (ASTNode cur = node.getParent(); cur != null; cur = cur.getParent()) {
			if (cur instanceof MethodDeclaration md) {
				return "equals".equals(md.getName().getIdentifier()) && md.parameters().size() == 1;
			}
		}
		return false;
	}
}
