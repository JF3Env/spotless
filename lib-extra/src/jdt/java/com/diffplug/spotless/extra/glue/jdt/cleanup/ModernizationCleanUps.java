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

import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.asBinary;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.asCall;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.erasedName;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.findNames;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.findSuperType;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.hasQualifiedName;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isPassive;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isSubType;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isType;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.negatedOperand;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.newCall;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.rewriteCleanUp;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.sameExpr;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.singleFragment;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.unwrap;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.wrapForParent;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.INSTANCEOF;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.JOIN;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.MAP_CLONING;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.MODERNIZE_HASH;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PRIMITIVE_PARSING;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PRIMITIVE_SERIALIZATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.SINGLE_USED_FIELD;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.STRINGBUILDER;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.USE_DIRECTLY_MAP_METHOD;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.USE_OBJECTS_EQUALS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.USE_STRING_IS_BLANK;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.USE_UNBOXING;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.BooleanLiteral;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.ConditionalExpression;
import org.eclipse.jdt.core.dom.DoStatement;
import org.eclipse.jdt.core.dom.EnhancedForStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.IBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.InfixExpression.Operator;
import org.eclipse.jdt.core.dom.InstanceofExpression;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.NullLiteral;
import org.eclipse.jdt.core.dom.NumberLiteral;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.Statement;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.StructuralPropertyDescriptor;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.WhileStatement;
import org.eclipse.jdt.ui.cleanup.ICleanUp;

import com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.RewriteContext;

/**
 * Headless implementations of Eclipse's API, primitive, collection, string, and field cleanups
 * whose Eclipse counterparts live exclusively in {@code org.eclipse.jdt.ui}.
 */
final class ModernizationCleanUps {

	private record WrapperSpec(String fqn, String simple, String primitive, String unboxMethod, String parseMethod) {}

	private static final Map<String, WrapperSpec> WRAPPERS = List.of(
			new WrapperSpec("java.lang.Boolean", "Boolean", "boolean", "booleanValue", "parseBoolean"),
			new WrapperSpec("java.lang.Byte", "Byte", "byte", "byteValue", "parseByte"),
			new WrapperSpec("java.lang.Short", "Short", "short", "shortValue", "parseShort"),
			new WrapperSpec("java.lang.Character", "Character", "char", "charValue", null),
			new WrapperSpec("java.lang.Integer", "Integer", "int", "intValue", "parseInt"),
			new WrapperSpec("java.lang.Long", "Long", "long", "longValue", "parseLong"),
			new WrapperSpec("java.lang.Float", "Float", "float", "floatValue", "parseFloat"),
			new WrapperSpec("java.lang.Double", "Double", "double", "doubleValue", "parseDouble"))
			.stream().collect(Collectors.toUnmodifiableMap(WrapperSpec::fqn, Function.identity()));

	private static final Set<String> CLONABLE_MAPS = Set.of(
			"java.util.HashMap", "java.util.LinkedHashMap", "java.util.TreeMap",
			"java.util.Hashtable", "java.util.IdentityHashMap", "java.util.WeakHashMap",
			"java.util.concurrent.ConcurrentHashMap");

	private static final Set<String> TRIM_METHODS = Set.of("trim", "strip");
	private static final Set<String> MAP_VIEWS = Set.of("keySet", "values", "entrySet");
	private static final Set<String> MAP_ZERO_ARG_DIRECT = Set.of("size", "isEmpty", "clear");
	private static final Map<String, String> MAP_ONE_ARG_DIRECT = Map.of(
			"keySet.contains", "containsKey",
			"values.contains", "containsValue");
	private static final Set<StructuralPropertyDescriptor> BOOLEAN_CONDITIONS = Set.of(
			IfStatement.EXPRESSION_PROPERTY, WhileStatement.EXPRESSION_PROPERTY, DoStatement.EXPRESSION_PROPERTY);
	private static final Set<String> HASH_HELPER_CALLS = Set.of("hashCode", "floatToIntBits");

	private ModernizationCleanUps() {}

	static ICleanUp useStringIsBlank() {
		return rewriteCleanUp("Use String.isBlank()", USE_STRING_IS_BLANK, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				if (asCall(node, "isEmpty", 0) != null
						&& node.getExpression() instanceof MethodInvocation inner
						&& inner.arguments().isEmpty()
						&& TRIM_METHODS.contains(inner.getName().getIdentifier())
						&& isType(inner.getExpression(), "java.lang.String")) {
					ctx.rewrite.replace(inner, ctx.copy(inner.getExpression()), null);
					ctx.rewrite.replace(node.getName(), ctx.ast.newSimpleName("isBlank"), null);
				}
			}
		}));
	}

	static ICleanUp useDirectlyMapMethod() {
		return rewriteCleanUp("Operate on Maps directly", USE_DIRECTLY_MAP_METHOD, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				if (!(node.getExpression() instanceof MethodInvocation viewCall)
						|| !viewCall.arguments().isEmpty()
						|| !isSubType(viewCall.getExpression(), "java.util.Map")) {
					return;
				}
				String view = viewCall.getName().getIdentifier();
				String method = node.getName().getIdentifier();
				int argCount = node.arguments().size();
				if (argCount == 0 && MAP_VIEWS.contains(view) && MAP_ZERO_ARG_DIRECT.contains(method)) {
					ctx.rewrite.replace(viewCall, ctx.copy(viewCall.getExpression()), null);
					return;
				}
				if (argCount == 1) {
					String target = "keySet".equals(view) && "remove".equals(method) && node.getParent() instanceof ExpressionStatement
							? "remove"
							: MAP_ONE_ARG_DIRECT.get(view + "." + method);
					if (target != null) {
						ctx.rewrite.replace(viewCall, ctx.copy(viewCall.getExpression()), null);
						ctx.rewrite.replace(node.getName(), ctx.ast.newSimpleName(target), null);
					}
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp mapCloning() {
		return rewriteCleanUp("Initialize map at creation", MAP_CLONING, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block block) {
				List<Statement> stmts = block.statements();
				for (int i = 0; i + 1 < stmts.size(); i++) {
					VariableDeclarationFragment frag = singleFragment(stmts.get(i));
					if (frag == null || !(frag.getInitializer() instanceof ClassInstanceCreation ctor)
							|| !ctor.arguments().isEmpty() || ctor.getAnonymousClassDeclaration() != null
							|| !CLONABLE_MAPS.contains(erasedName(ctor.resolveTypeBinding()))) {
						continue;
					}
					MethodInvocation putAll = stmts.get(i + 1) instanceof ExpressionStatement es
							? asCall(es.getExpression(), "putAll", 1)
							: null;
					if (putAll != null && isNamed(putAll.getExpression(), frag.getName().getIdentifier())) {
						Expression sourceMap = (Expression) putAll.arguments().get(0);
						if (isSubType(sourceMap, "java.util.Map")) {
							ctx.rewrite.getListRewrite(ctor, ClassInstanceCreation.ARGUMENTS_PROPERTY)
									.insertLast(ctx.copy(sourceMap), null);
							ctx.rewrite.remove(stmts.get(i + 1), null);
						}
					}
				}
			}
		}));
	}

	static ICleanUp primitiveParsing() {
		return rewriteCleanUp("Primitive parsing", PRIMITIVE_PARSING, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				WrapperSpec spec = node.arguments().isEmpty() ? wrapperSpecOf(node.getExpression()) : null;
				if (spec == null || spec.parseMethod == null || !spec.unboxMethod.equals(node.getName().getIdentifier())) {
					return;
				}
				List<Expression> args = wrapperFactoryArgs(node.getExpression());
				if (args.isEmpty() || !isType(args.get(0), "java.lang.String")) {
					return;
				}
				Expression[] copied = args.stream().map(ctx::copy).toArray(Expression[]::new);
				ctx.rewrite.replace(node, newCall(ctx.ast, ctx.ast.newSimpleName(spec.simple), spec.parseMethod, copied), null);
			}
		}));
	}

	static ICleanUp primitiveSerialization() {
		return rewriteCleanUp("Primitive serialization", PRIMITIVE_SERIALIZATION, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				WrapperSpec spec = asCall(node, "toString", 0) != null ? wrapperSpecOf(node.getExpression()) : null;
				if (spec == null) {
					return;
				}
				List<Expression> args = wrapperFactoryArgs(node.getExpression());
				if (args.size() != 1 || !isType(args.get(0), spec.primitive)) {
					return;
				}
				ctx.rewrite.replace(node,
						newCall(ctx.ast, ctx.ast.newSimpleName(spec.simple), "toString", ctx.copy(args.get(0))), null);
			}
		}));
	}

	@SuppressWarnings("unchecked")
	private static List<Expression> wrapperFactoryArgs(Expression expr) {
		Expression inner = unwrap(expr);
		if (inner instanceof MethodInvocation call && "valueOf".equals(call.getName().getIdentifier())) {
			return call.arguments();
		}
		if (inner instanceof ClassInstanceCreation ctor) {
			return ctor.arguments();
		}
		return List.of();
	}

	private static WrapperSpec wrapperSpecOf(Expression expr) {
		ITypeBinding binding = expr == null ? null : expr.resolveTypeBinding();
		return binding == null ? null : WRAPPERS.get(binding.getQualifiedName());
	}

	static ICleanUp useUnboxing() {
		return rewriteCleanUp("Use unboxing", USE_UNBOXING, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				WrapperSpec spec = node.arguments().isEmpty() ? wrapperSpecOf(node.getExpression()) : null;
				if (spec != null && spec.unboxMethod.equals(node.getName().getIdentifier())
						&& expectsPrimitive(node, spec.primitive)) {
					ctx.rewrite.replace(node, ctx.copy(node.getExpression()), null);
				}
			}
		}));
	}

	private static boolean expectsPrimitive(MethodInvocation node, String primitive) {
		ASTNode parent = node.getParent();
		if (parent instanceof VariableDeclarationFragment frag) {
			return isType(frag.getName(), primitive);
		}
		if (parent instanceof Assignment assign) {
			return isType(assign.getLeftHandSide(), primitive);
		}
		if (parent instanceof ReturnStatement) {
			return enclosingMethodReturns(parent, primitive);
		}
		if (BOOLEAN_CONDITIONS.contains(node.getLocationInParent())
				|| (parent instanceof Expression pe && negatedOperand(pe) == node)) {
			return true;
		}
		if (parent instanceof InfixExpression infix && infix.extendedOperands().isEmpty()) {
			Expression other = infix.getLeftOperand() == node ? infix.getRightOperand() : infix.getLeftOperand();
			ITypeBinding otherType = other.resolveTypeBinding();
			return otherType != null && otherType.isPrimitive();
		}
		return false;
	}

	private static boolean enclosingMethodReturns(ASTNode node, String primitive) {
		ASTNode cur = node.getParent();
		while (cur != null && !(cur instanceof MethodDeclaration) && !(cur instanceof LambdaExpression)) {
			cur = cur.getParent();
		}
		return cur instanceof MethodDeclaration method
				&& method.getReturnType2() instanceof PrimitiveType pt
				&& primitive.equals(pt.getPrimitiveTypeCode().toString());
	}

	@SuppressWarnings("unchecked")
	static ICleanUp objectsEquals() {
		return rewriteCleanUp("Use Objects.equals()", USE_OBJECTS_EQUALS, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(InfixExpression node) {
				// (a == b) || (a != null && a.equals(b))
				InfixExpression or = asBinary(node, Operator.CONDITIONAL_OR);
				InfixExpression eq = or == null ? null : asBinary(or.getLeftOperand(), Operator.EQUALS);
				InfixExpression guard = eq == null ? null : asBinary(or.getRightOperand(), Operator.CONDITIONAL_AND);
				if (guard != null) {
					Expression a = eq.getLeftOperand();
					Expression b = eq.getRightOperand();
					Expression nonNull = nullCheckedExpr(guard.getLeftOperand(), Operator.NOT_EQUALS);
					if (nonNull != null && isPassive(a) && isPassive(b)) {
						Expression other = sameExpr(nonNull, a) ? b : sameExpr(nonNull, b) ? a : null;
						if (other != null && isEqualsCall(guard.getRightOperand(), nonNull, other)) {
							ctx.rewrite.replace(node, callObjectsEquals(ctx, a, b), null);
						}
					}
				}
			}

			@Override
			public void endVisit(ConditionalExpression node) {
				// a == null ? b == null : a.equals(b)
				Expression a = nullCheckedExpr(node.getExpression(), Operator.EQUALS);
				Expression b = nullCheckedExpr(node.getThenExpression(), Operator.EQUALS);
				if (a != null && b != null && isPassive(a) && isPassive(b)
						&& isEqualsCall(node.getElseExpression(), a, b)) {
					ctx.rewrite.replace(node, callObjectsEquals(ctx, a, b), null);
				}
			}

			@Override
			public void endVisit(IfStatement node) {
				// Eclipse-generated equals(): if (a == null) { if (b != null) return false; } else if (!a.equals(b)) return false;
				Expression a = nullCheckedExpr(node.getExpression(), Operator.EQUALS);
				if (a == null || !(node.getElseStatement() instanceof IfStatement elseIf)
						|| elseIf.getElseStatement() != null) {
					return;
				}
				Statement innerThen = singleStatement(node.getThenStatement());
				Statement elseReturn = singleStatement(elseIf.getThenStatement());
				if (!(innerThen instanceof IfStatement nullBranch) || nullBranch.getElseStatement() != null
						|| !isReturnFalse(singleStatement(nullBranch.getThenStatement())) || !isReturnFalse(elseReturn)) {
					return;
				}
				Expression b = nullCheckedExpr(nullBranch.getExpression(), Operator.NOT_EQUALS);
				Expression negated = negatedOperand(elseIf.getExpression());
				if (b != null && isPassive(a) && isPassive(b) && isEqualsCall(negated, a, b)) {
					PrefixExpression cond = ctx.ast.newPrefixExpression();
					cond.setOperator(PrefixExpression.Operator.NOT);
					cond.setOperand(callObjectsEquals(ctx, a, b));
					Block body = ctx.ast.newBlock();
					body.statements().add(ctx.copy(elseReturn));
					IfStatement replacement = ctx.ast.newIfStatement();
					replacement.setExpression(cond);
					replacement.setThenStatement(body);
					ctx.rewrite.replace(node, replacement, null);
				}
			}
		}));
	}

	private static Expression nullCheckedExpr(Expression expr, Operator op) {
		InfixExpression inf = asBinary(expr, op);
		if (inf == null) {
			return null;
		}
		if (inf.getRightOperand() instanceof NullLiteral) {
			return inf.getLeftOperand();
		}
		return inf.getLeftOperand() instanceof NullLiteral ? inf.getRightOperand() : null;
	}

	private static boolean isEqualsCall(Expression expr, Expression receiver, Expression arg) {
		MethodInvocation call = asCall(unwrap(expr), "equals", 1);
		return call != null && call.getExpression() != null
				&& sameExpr(call.getExpression(), receiver)
				&& sameExpr((Expression) call.arguments().get(0), arg);
	}

	@SuppressWarnings("unchecked")
	private static Statement singleStatement(Statement stmt) {
		if (stmt instanceof Block block) {
			List<Statement> stmts = block.statements();
			return stmts.size() == 1 ? stmts.get(0) : null;
		}
		return stmt;
	}

	private static boolean isReturnFalse(Statement stmt) {
		return stmt instanceof ReturnStatement ret
				&& ret.getExpression() instanceof BooleanLiteral lit && !lit.booleanValue();
	}

	private static MethodInvocation callObjectsEquals(RewriteContext ctx, Expression a, Expression b) {
		String qualifier = ctx.addImport("java.util.Objects");
		return newCall(ctx.ast, ctx.ast.newName(qualifier), "equals", ctx.copy(a), ctx.copy(b));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp objectsHash() {
		return rewriteCleanUp("Use Objects.hash()", MODERNIZE_HASH, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodDeclaration node) {
				if (!"hashCode".equals(node.getName().getIdentifier()) || !node.parameters().isEmpty()
						|| node.getBody() == null) {
					return;
				}
				List<Statement> stmts = node.getBody().statements();
				if (stmts.size() < 4) {
					return;
				}
				String primeName = intVarName(stmts.get(0), "31");
				String resultName = intVarName(stmts.get(1), "1");
				if (primeName == null || resultName == null
						|| !(stmts.get(stmts.size() - 1) instanceof ReturnStatement ret)
						|| !isNamed(ret.getExpression(), resultName)) {
					return;
				}
				List<Expression> fields = new ArrayList<>();
				for (int i = 2; i < stmts.size() - 1; i++) {
					Expression term = extractHashStep(stmts.get(i), primeName, resultName);
					if (term == null) {
						return;
					}
					fields.add(term);
				}
				String qualifier = ctx.addImport("java.util.Objects");
				Expression[] args = fields.stream().map(ctx::copy).toArray(Expression[]::new);
				ReturnStatement newRet = ctx.ast.newReturnStatement();
				newRet.setExpression(newCall(ctx.ast, ctx.ast.newName(qualifier), "hash", args));
				Block newBody = ctx.ast.newBlock();
				newBody.statements().add(newRet);
				ctx.rewrite.replace(node.getBody(), newBody, null);
			}
		}));
	}

	private static String intVarName(Statement stmt, String literalValue) {
		VariableDeclarationFragment frag = singleFragment(stmt);
		return frag != null && isNumber(frag.getInitializer(), literalValue) ? frag.getName().getIdentifier() : null;
	}

	private static boolean isNumber(Expression expr, String token) {
		return expr instanceof NumberLiteral num && token.equals(num.getToken());
	}

	private static boolean isNamed(ASTNode node, String name) {
		return node instanceof SimpleName sn && name.equals(sn.getIdentifier());
	}

	private static Expression extractHashStep(Statement stmt, String primeName, String resultName) {
		if (!(stmt instanceof ExpressionStatement exprStmt)
				|| !(exprStmt.getExpression() instanceof Assignment assign)
				|| assign.getOperator() != Assignment.Operator.ASSIGN
				|| !isNamed(assign.getLeftHandSide(), resultName)) {
			return null;
		}
		InfixExpression sum = asBinary(assign.getRightHandSide(), Operator.PLUS);
		InfixExpression prod = sum == null ? null : asBinary(sum.getLeftOperand(), Operator.TIMES);
		if (prod == null || !isNamed(prod.getLeftOperand(), primeName) || !isNamed(prod.getRightOperand(), resultName)) {
			return null;
		}
		Expression term = unwrap(sum.getRightOperand());
		if (term instanceof ConditionalExpression cond) {
			Expression nullable = nullCheckedExpr(cond.getExpression(), Operator.EQUALS);
			MethodInvocation hashCall = asCall(cond.getElseExpression(), "hashCode", 0);
			if (nullable != null && isNumber(cond.getThenExpression(), "0")
					&& hashCall != null && hashCall.getExpression() != null
					&& sameExpr(hashCall.getExpression(), nullable)) {
				return nullable;
			}
			return isNumber(cond.getThenExpression(), "1231") && isNumber(cond.getElseExpression(), "1237")
					? cond.getExpression()
					: null;
		}
		if (term instanceof MethodInvocation call && call.arguments().size() == 1
				&& HASH_HELPER_CALLS.contains(call.getName().getIdentifier())) {
			return (Expression) call.arguments().get(0);
		}
		return term instanceof SimpleName || term instanceof FieldAccess ? term : null;
	}

	static ICleanUp instanceofKeyword() {
		return rewriteCleanUp("Use instanceof keyword", INSTANCEOF, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				if (asCall(node, "isInstance", 1) == null || !(node.getExpression() instanceof TypeLiteral typeLit)) {
					return;
				}
				Type targetType = typeLit.getType();
				if (targetType.isPrimitiveType()) {
					return;
				}
				InstanceofExpression replacement = ctx.ast.newInstanceofExpression();
				replacement.setLeftOperand(ctx.copy((Expression) node.arguments().get(0)));
				replacement.setRightOperand(ctx.copy(targetType));
				ctx.rewrite.replace(node, wrapForParent(ctx.ast, node, replacement), null);
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp stringJoin() {
		return rewriteCleanUp("Use String.join()", JOIN, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block block) {
				List<Statement> stmts = block.statements();
				for (int i = 0; i + 2 < stmts.size(); i++) {
					VariableDeclarationFragment frag = singleFragment(stmts.get(i));
					if (frag == null || !(frag.getInitializer() instanceof ClassInstanceCreation ctor)
							|| !ctor.arguments().isEmpty() || !isType(ctor, "java.lang.StringBuilder")
							|| !(stmts.get(i + 1) instanceof EnhancedForStatement loop)) {
						continue;
					}
					String sbName = frag.getName().getIdentifier();
					Expression delimiter = extractJoinDelimiter(loop, sbName);
					if (delimiter == null || !isStringCollectionOrArray(loop.getExpression())) {
						continue;
					}
					List<SimpleName> refs = findNames(stmts.get(i + 2), sbName);
					if (refs.size() != 1) {
						continue;
					}
					MethodInvocation toStr = asCall(refs.get(0).getParent(), "toString", 0);
					if (toStr == null || toStr.getExpression() != refs.get(0) || isUsedInTail(stmts, i + 3, sbName)) {
						continue;
					}
					ctx.rewrite.remove(stmts.get(i), null);
					ctx.rewrite.remove(loop, null);
					ctx.rewrite.replace(toStr,
							newCall(ctx.ast, ctx.ast.newSimpleName("String"), "join",
									ctx.copy(delimiter), ctx.copy(loop.getExpression())),
							null);
				}
			}
		}));
	}

	private static Expression extractJoinDelimiter(EnhancedForStatement loop, String sbName) {
		if (!(loop.getBody() instanceof Block body) || body.statements().size() != 2) {
			return null;
		}
		if (!(body.statements().get(0) instanceof IfStatement guard) || guard.getElseStatement() != null
				|| !isNonEmptyBuilderCheck(guard.getExpression(), sbName)) {
			return null;
		}
		Expression delim = appendArg(singleStatement(guard.getThenStatement()), sbName);
		Expression item = appendArg((Statement) body.statements().get(1), sbName);
		return isNamed(item, loop.getParameter().getName().getIdentifier())
				&& isSubType(delim, "java.lang.CharSequence") ? delim : null;
	}

	private static boolean isNonEmptyBuilderCheck(Expression cond, String sbName) {
		Expression c = unwrap(cond);
		if (c instanceof InfixExpression inf
				&& (inf.getOperator() == Operator.GREATER || inf.getOperator() == Operator.NOT_EQUALS)) {
			MethodInvocation len = asCall(inf.getLeftOperand(), "length", 0);
			return len != null && isNamed(len.getExpression(), sbName) && isNumber(inf.getRightOperand(), "0");
		}
		MethodInvocation isEmpty = asCall(negatedOperand(c), "isEmpty", 0);
		return isEmpty != null && isNamed(isEmpty.getExpression(), sbName);
	}

	private static Expression appendArg(Statement stmt, String sbName) {
		MethodInvocation call = stmt instanceof ExpressionStatement es ? asCall(es.getExpression(), "append", 1) : null;
		return call != null && isNamed(call.getExpression(), sbName) ? (Expression) call.arguments().get(0) : null;
	}

	private static boolean isStringCollectionOrArray(Expression expr) {
		ITypeBinding binding = expr.resolveTypeBinding();
		if (binding == null) {
			return false;
		}
		if (binding.isArray()) {
			return binding.getDimensions() == 1 && "java.lang.String".equals(binding.getElementType().getQualifiedName());
		}
		ITypeBinding iterable = findSuperType(binding, "java.lang.Iterable");
		return iterable != null && iterable.getTypeArguments().length == 1
				&& isSubType(iterable.getTypeArguments()[0], "java.lang.CharSequence");
	}

	private static boolean isUsedInTail(List<Statement> stmts, int fromIndex, String name) {
		for (int i = fromIndex; i < stmts.size(); i++) {
			if (!findNames(stmts.get(i), name).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	static ICleanUp stringBuilder() {
		return rewriteCleanUp("Replace String concatenation by StringBuilder", STRINGBUILDER,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(Block block) {
						List<Statement> stmts = block.statements();
						for (int i = 0; i + 2 < stmts.size(); i++) {
							VariableDeclarationFragment frag = singleFragment(stmts.get(i));
							if (frag == null || frag.getInitializer() == null || frag.getInitializer() instanceof NullLiteral) {
								continue;
							}
							VariableDeclarationStatement decl = (VariableDeclarationStatement) stmts.get(i);
							if (!hasQualifiedName(decl.getType().resolveBinding(), "java.lang.String")) {
								continue;
							}
							String varName = frag.getName().getIdentifier();
							List<Assignment> appends = new ArrayList<>();
							int j = i + 1;
							while (j < stmts.size() && stmts.get(j) instanceof ExpressionStatement es
									&& es.getExpression() instanceof Assignment assign
									&& assign.getOperator() == Assignment.Operator.PLUS_ASSIGN
									&& isNamed(assign.getLeftHandSide(), varName)) {
								appends.add(assign);
								j++;
							}
							if (appends.size() < 2) {
								continue;
							}
							List<SimpleName> tailNames = new ArrayList<>();
							for (int k = j; k < stmts.size(); k++) {
								tailNames.addAll(findNames(stmts.get(k), varName));
							}
							if (tailNames.isEmpty() || tailNames.stream().anyMatch(ModernizationCleanUps::isAssignmentTarget)) {
								continue;
							}
							ctx.rewrite.replace(decl.getType(), ctx.ast.newSimpleType(ctx.ast.newSimpleName("StringBuilder")), null);
							ctx.rewrite.replace(frag.getInitializer(), newStringBuilderInit(ctx, frag.getInitializer()), null);
							for (Assignment append : appends) {
								ctx.rewrite.replace(append,
										newCall(ctx.ast, ctx.ast.newSimpleName(varName), "append", ctx.copy(append.getRightHandSide())),
										null);
							}
							for (SimpleName read : tailNames) {
								if (!(read.getParent() instanceof FieldAccess)) {
									ctx.rewrite.replace(read, newCall(ctx.ast, ctx.ast.newSimpleName(varName), "toString"), null);
								}
							}
						}
					}
				}));
	}

	private static boolean isAssignmentTarget(SimpleName name) {
		return name.getParent() instanceof Assignment assign && assign.getLeftHandSide() == name;
	}

	@SuppressWarnings("unchecked")
	private static Expression newStringBuilderInit(RewriteContext ctx, Expression init) {
		ClassInstanceCreation ctor = ctx.ast.newClassInstanceCreation();
		ctor.setType(ctx.ast.newSimpleType(ctx.ast.newSimpleName("StringBuilder")));
		if (init instanceof StringLiteral lit) {
			if (!lit.getLiteralValue().isEmpty()) {
				ctor.arguments().add(ctx.copy(init));
			}
			return ctor;
		}
		// Use append(init) for non-literal Strings so null matches Java's String concatenation.
		return newCall(ctx.ast, ctor, "append", ctx.copy(init));
	}

	static ICleanUp singleUsedField() {
		return rewriteCleanUp("Convert single-used field to local variable", SINGLE_USED_FIELD,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(TypeDeclaration typeDecl) {
						for (FieldDeclaration field : typeDecl.getFields()) {
							if (isEligiblePrivateField(field)) {
								IVariableBinding binding = ((VariableDeclarationFragment) field.fragments().get(0)).resolveBinding();
								convertFieldIfLocal(typeDecl, field, binding, ctx);
							}
						}
					}
				}));
	}

	@SuppressWarnings("unchecked")
	private static boolean isEligiblePrivateField(FieldDeclaration field) {
		int mods = field.getModifiers();
		return Modifier.isPrivate(mods) && !Modifier.isStatic(mods) && field.fragments().size() == 1
				&& ((VariableDeclarationFragment) field.fragments().get(0)).getInitializer() == null
				&& ((List<?>) field.modifiers()).stream().noneMatch(Annotation.class::isInstance);
	}

	private static void convertFieldIfLocal(
			TypeDeclaration typeDecl, FieldDeclaration field, IVariableBinding binding, RewriteContext ctx) {
		MethodDeclaration[] owner = {null};
		boolean[] unsafe = {false};
		List<ASTNode> refs = new ArrayList<>();
		typeDecl.accept(new ASTVisitor() {
			@Override
			public boolean visit(FieldDeclaration node) {
				return node != field;
			}

			@Override
			public void endVisit(SimpleName node) {
				IBinding resolved = node.resolveBinding();
				if (resolved == null || !resolved.isEqualTo(binding)) {
					return;
				}
				ASTNode access = node;
				if (node.getParent() instanceof QualifiedName qn && qn.getName() == node) {
					unsafe[0] = true;
					return;
				}
				if (node.getParent() instanceof FieldAccess fa) {
					if (!(fa.getExpression() instanceof ThisExpression te) || te.getQualifier() != null) {
						unsafe[0] = true;
						return;
					}
					access = fa;
				}
				MethodDeclaration enclosing = directEnclosingMethod(access, typeDecl);
				if (enclosing == null || enclosing.isConstructor() || (owner[0] != null && owner[0] != enclosing)) {
					unsafe[0] = true;
					return;
				}
				owner[0] = enclosing;
				refs.add(access);
			}
		});
		if (unsafe[0] || owner[0] == null) {
			return;
		}
		ASTNode firstRef = refs.get(0);
		if (!(firstRef.getParent() instanceof Assignment assign)
				|| assign.getOperator() != Assignment.Operator.ASSIGN
				|| !(assign.getParent() instanceof ExpressionStatement firstStmt)
				|| firstStmt.getParent() != owner[0].getBody()
				|| containsBinding(assign.getRightHandSide(), binding)) {
			return;
		}
		VariableDeclarationFragment localFrag = ctx.ast.newVariableDeclarationFragment();
		localFrag.setName(ctx.ast.newSimpleName(binding.getName()));
		localFrag.setInitializer(ctx.copy(assign.getRightHandSide()));
		VariableDeclarationStatement localDecl = ctx.ast.newVariableDeclarationStatement(localFrag);
		localDecl.setType(ctx.copy(field.getType()));
		ctx.rewrite.replace(firstStmt, localDecl, null);
		for (int i = 1; i < refs.size(); i++) {
			if (refs.get(i) instanceof FieldAccess fa) {
				ctx.rewrite.replace(fa, ctx.ast.newSimpleName(binding.getName()), null);
			}
		}
		ctx.rewrite.remove(field, null);
	}

	private static MethodDeclaration directEnclosingMethod(ASTNode node, TypeDeclaration expectedOwner) {
		for (ASTNode cur = node.getParent(); cur != expectedOwner; cur = cur.getParent()) {
			if (cur instanceof MethodDeclaration method) {
				return method.getParent() == expectedOwner ? method : null;
			}
			if (cur instanceof LambdaExpression) {
				return null;
			}
		}
		return null;
	}

	private static boolean containsBinding(Expression expr, IVariableBinding binding) {
		return findNames(expr, binding.getName()).stream()
				.anyMatch(n -> binding.isEqualTo(n.resolveBinding()));
	}
}
