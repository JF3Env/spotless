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
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.COLLECTION_CLONING;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED;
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
import org.eclipse.jdt.core.dom.ArrayAccess;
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
import org.eclipse.jdt.core.dom.ForStatement;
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
import org.eclipse.jdt.core.dom.PostfixExpression;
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
import org.eclipse.jdt.core.dom.VariableDeclarationExpression;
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

	private static final Set<String> CLONABLE_COLLECTIONS = Set.of(
			"java.util.ArrayList", "java.util.LinkedList", "java.util.Vector",
			"java.util.HashSet", "java.util.LinkedHashSet",
			"java.util.TreeSet", "java.util.concurrent.ConcurrentSkipListSet",
			"java.util.ArrayDeque", "java.util.concurrent.ConcurrentLinkedDeque",
			"java.util.concurrent.ConcurrentLinkedQueue", "java.util.concurrent.CopyOnWriteArrayList",
			"java.util.concurrent.CopyOnWriteArraySet", "java.util.concurrent.LinkedBlockingDeque",
			"java.util.concurrent.LinkedBlockingQueue", "java.util.concurrent.LinkedTransferQueue");

	private static final Set<String> SORTED_COLLECTIONS = Set.of(
			"java.util.TreeSet", "java.util.concurrent.ConcurrentSkipListSet");

	private static final Set<String> TRIM_METHODS = Set.of("strip", "stripLeading", "stripTrailing");
	private static final Set<String> MAP_VIEWS = Set.of("keySet", "values", "entrySet");
	private static final Set<String> MAP_ZERO_ARG_DIRECT = Set.of("size", "isEmpty", "clear");
	private static final Map<String, String> MAP_ONE_ARG_DIRECT = Map.of(
			"keySet.contains", "containsKey",
			"values.contains", "containsValue");
	private static final Set<StructuralPropertyDescriptor> BOOLEAN_CONDITIONS = Set.of(
			IfStatement.EXPRESSION_PROPERTY, WhileStatement.EXPRESSION_PROPERTY, DoStatement.EXPRESSION_PROPERTY);
	private static final Set<String> HASH_HELPER_CALLS = Set.of("hashCode", "floatToIntBits");
	private static final Set<String> HASH_RECEIVERS = Set.of(
			"java.util.Objects", "java.lang.Boolean", "java.lang.Byte", "java.lang.Short",
			"java.lang.Character", "java.lang.Integer", "java.lang.Long",
			"java.lang.Float", "java.lang.Double");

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

	static ICleanUp mapCloning() {
		return cloningCleanUp("Initialize map at creation", MAP_CLONING,
				CLONABLE_MAPS, "putAll", "java.util.Map", Set.of("java.util.TreeMap"), "java.util.SortedMap");
	}

	static ICleanUp collectionCloning() {
		return cloningCleanUp("Initialize collection at creation", COLLECTION_CLONING,
				CLONABLE_COLLECTIONS, "addAll", "java.util.Collection", SORTED_COLLECTIONS, "java.util.SortedSet");
	}

	@SuppressWarnings("unchecked")
	private static ICleanUp cloningCleanUp(String name, String optionKey, Set<String> clonableTypes,
			String bulkMethod, String sourceBaseType, Set<String> sortedTargets, String sortedSourceType) {
		return rewriteCleanUp(name, optionKey, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block block) {
				List<Statement> stmts = block.statements();
				for (int i = 0; i + 1 < stmts.size(); i++) {
					VariableDeclarationFragment frag = singleFragment(stmts.get(i));
					if (frag == null || !(frag.getInitializer() instanceof ClassInstanceCreation ctor)
							|| !ctor.arguments().isEmpty()) {
						continue;
					}
					String ctorType = erasedName(ctor.resolveTypeBinding());
					if (!clonableTypes.contains(ctorType)) {
						continue;
					}
					MethodInvocation bulkCall = stmts.get(i + 1) instanceof ExpressionStatement es
							? asCall(es.getExpression(), bulkMethod, 1)
							: null;
					if (bulkCall != null && isNamed(bulkCall.getExpression(), frag.getName().getIdentifier())) {
						Expression source = (Expression) bulkCall.arguments().get(0);
						if (isSubType(source, sourceBaseType)
								&& !(sortedTargets.contains(ctorType) && isSubType(source, sortedSourceType))) {
							ctx.rewrite.getListRewrite(ctor, ClassInstanceCreation.ARGUMENTS_PROPERTY)
									.insertLast(ctx.copy(source), null);
							ctx.rewrite.remove(stmts.get(i + 1), null);
						}
					}
				}
			}
		}));
	}

	static ICleanUp systemPropertyBoolean() {
		return rewriteCleanUp("Use Boolean.getBoolean()",
				opts -> opts.isEnabled(CONSTANTS_FOR_SYSTEM_PROPERTY) && opts.isEnabled(CONSTANTS_FOR_SYSTEM_PROPERTY_BOXED),
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(MethodInvocation node) {
						if (asCall(node, "parseBoolean", 1) == null
								|| node.getExpression() == null
								|| !"java.lang.Boolean".equals(erasedName(node.getExpression().resolveTypeBinding()))) {
							return;
						}
						MethodInvocation getProp = asCall(unwrap((Expression) node.arguments().get(0)), "getProperty", 1);
						if (getProp == null || getProp.getExpression() == null
								|| !"java.lang.System".equals(erasedName(getProp.getExpression().resolveTypeBinding()))) {
							return;
						}
						Expression key = (Expression) getProp.arguments().get(0);
						ctx.rewrite.replace(node,
								newCall(ctx.ast, ctx.ast.newSimpleName("Boolean"), "getBoolean", ctx.copy(key)), null);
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

	private static WrapperSpec unboxSpecOf(Expression expr) {
		if (!(unwrap(expr) instanceof MethodInvocation call) || !call.arguments().isEmpty()) {
			return null;
		}
		WrapperSpec spec = wrapperSpecOf(call.getExpression());
		return spec != null && spec.unboxMethod.equals(call.getName().getIdentifier()) ? spec : null;
	}

	private static boolean isVarDeclaration(ASTNode node) {
		return (node instanceof VariableDeclarationStatement decl && decl.getType().isVar())
				|| (node instanceof VariableDeclarationExpression expr && expr.getType().isVar());
	}

	static ICleanUp useUnboxing() {
		return rewriteCleanUp("Use unboxing", USE_UNBOXING, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(MethodInvocation node) {
				WrapperSpec spec = unboxSpecOf(node);
				if (spec != null && expectsPrimitive(node, spec.primitive)) {
					ctx.rewrite.replace(node, ctx.copy(node.getExpression()), null);
				}
			}
		}));
	}

	private static boolean expectsPrimitive(MethodInvocation node, String primitive) {
		ASTNode parent = node.getParent();
		if (parent instanceof VariableDeclarationFragment frag) {
			return !isVarDeclaration(frag.getParent()) && isType(frag.getName(), primitive);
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
			if (otherType == null || !otherType.isPrimitive()) {
				return false;
			}
			Operator op = infix.getOperator();
			return (op != Operator.EQUALS && op != Operator.NOT_EQUALS) || unboxSpecOf(other) == null;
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
		Expression extracted = null;
		if (term instanceof ConditionalExpression cond) {
			Expression nullable = nullCheckedExpr(cond.getExpression(), Operator.EQUALS);
			MethodInvocation hashCall = asCall(cond.getElseExpression(), "hashCode", 0);
			if (nullable != null && isNumber(cond.getThenExpression(), "0")
					&& hashCall != null && hashCall.getExpression() != null
					&& sameExpr(hashCall.getExpression(), nullable)) {
				extracted = nullable;
			} else if (isNumber(cond.getThenExpression(), "1231") && isNumber(cond.getElseExpression(), "1237")) {
				extracted = cond.getExpression();
			}
		} else if (term instanceof MethodInvocation call && call.arguments().size() == 1
				&& HASH_HELPER_CALLS.contains(call.getName().getIdentifier())
				&& call.getExpression() != null
				&& HASH_RECEIVERS.contains(erasedName(call.getExpression().resolveTypeBinding()))) {
			extracted = (Expression) call.arguments().get(0);
		} else if (term instanceof SimpleName || term instanceof FieldAccess) {
			extracted = term;
		}
		return extracted != null && !isArray(extracted) ? extracted : null;
	}

	private static boolean isArray(Expression expr) {
		ITypeBinding binding = expr.resolveTypeBinding();
		return binding == null || binding.isArray();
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

	private record JoinMatch(Statement toRemoveExtra, Statement loop, Expression delimiter, Expression source, int nextIndex) {}

	@SuppressWarnings("unchecked")
	static ICleanUp stringJoin() {
		return rewriteCleanUp("Use String.join()", JOIN, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block block) {
				List<Statement> stmts = block.statements();
				for (int i = 0; i < stmts.size(); i++) {
					VariableDeclarationFragment frag = singleFragment(stmts.get(i));
					if (frag == null || !(frag.getInitializer() instanceof ClassInstanceCreation ctor)
							|| !ctor.arguments().isEmpty() || !isType(ctor, "java.lang.StringBuilder")) {
						continue;
					}
					String sbName = frag.getName().getIdentifier();
					JoinMatch match = matchFirstFlagJoin(stmts, i, sbName);
					if (match == null) {
						match = matchIndexedJoin(stmts, i, sbName);
					}
					if (match == null || !(match.delimiter instanceof StringLiteral)
							|| !isStringCollectionOrArray(match.source)) {
						continue;
					}
					List<SimpleName> refs = findNames(stmts.get(match.nextIndex), sbName);
					if (refs.size() != 1) {
						continue;
					}
					MethodInvocation toStr = asCall(refs.get(0).getParent(), "toString", 0);
					if (toStr == null || toStr.getExpression() != refs.get(0)
							|| isUsedInTail(stmts, match.nextIndex + 1, sbName)) {
						continue;
					}
					ctx.rewrite.remove(stmts.get(i), null);
					if (match.toRemoveExtra != null) {
						ctx.rewrite.remove(match.toRemoveExtra, null);
					}
					ctx.rewrite.remove(match.loop, null);
					ctx.rewrite.replace(toStr,
							newCall(ctx.ast, ctx.ast.newSimpleName("String"), "join",
									ctx.copy(match.delimiter), ctx.copy(match.source)),
							null);
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	private static JoinMatch matchFirstFlagJoin(List<Statement> stmts, int sbIndex, String sbName) {
		if (sbIndex + 3 >= stmts.size()) {
			return null;
		}
		VariableDeclarationFragment firstFrag = singleFragment(stmts.get(sbIndex + 1));
		if (firstFrag == null || !(firstFrag.getInitializer() instanceof BooleanLiteral lit) || !lit.booleanValue()
				|| !(stmts.get(sbIndex + 2) instanceof EnhancedForStatement loop)
				|| !(loop.getBody() instanceof Block body)) {
			return null;
		}
		String firstName = firstFrag.getName().getIdentifier();
		if (isUsedInTail(stmts, sbIndex + 3, firstName)) {
			return null;
		}
		List<Statement> bodyStmts = body.statements();
		Expression delim = null;
		Statement appendItemStmt = null;
		if (bodyStmts.size() == 2 && bodyStmts.get(0) instanceof IfStatement guard
				&& isNamed(unwrap(guard.getExpression()), firstName)
				&& isAssignFalse(singleStatement(guard.getThenStatement()), firstName)) {
			delim = appendArg(singleStatement(guard.getElseStatement()), sbName);
			appendItemStmt = bodyStmts.get(1);
		} else if (bodyStmts.size() == 3 && bodyStmts.get(0) instanceof IfStatement guard
				&& guard.getElseStatement() == null
				&& isNamed(negatedOperand(guard.getExpression()), firstName)
				&& isAssignFalse(bodyStmts.get(1), firstName)) {
			delim = appendArg(singleStatement(guard.getThenStatement()), sbName);
			appendItemStmt = bodyStmts.get(2);
		}
		if (!isNamed(appendArg(appendItemStmt, sbName), loop.getParameter().getName().getIdentifier())) {
			return null;
		}
		return new JoinMatch(stmts.get(sbIndex + 1), loop, delim, loop.getExpression(), sbIndex + 3);
	}

	@SuppressWarnings("unchecked")
	private static JoinMatch matchIndexedJoin(List<Statement> stmts, int sbIndex, String sbName) {
		if (sbIndex + 2 >= stmts.size()
				|| !(stmts.get(sbIndex + 1) instanceof ForStatement loop)
				|| loop.initializers().size() != 1 || loop.updaters().size() != 1
				|| !(loop.initializers().get(0) instanceof VariableDeclarationExpression initExpr)
				|| initExpr.fragments().size() != 1
				|| !(loop.getBody() instanceof Block body) || body.statements().size() != 2) {
			return null;
		}
		VariableDeclarationFragment idxFrag = (VariableDeclarationFragment) initExpr.fragments().get(0);
		String idxName = idxFrag.getName().getIdentifier();
		if (!isNumber(idxFrag.getInitializer(), "0") || !isUnitIncrement((Expression) loop.updaters().get(0), idxName)) {
			return null;
		}
		InfixExpression bound = asBinary(loop.getExpression(), Operator.LESS);
		if (bound == null || !isNamed(bound.getLeftOperand(), idxName)) {
			return null;
		}
		if (!(body.statements().get(0) instanceof IfStatement guard) || guard.getElseStatement() != null
				|| !isPositiveIndexCheck(guard.getExpression(), idxName)) {
			return null;
		}
		Expression delim = appendArg(singleStatement(guard.getThenStatement()), sbName);
		Expression item = appendArg((Statement) body.statements().get(1), sbName);
		Expression source = matchIndexedSource(bound.getRightOperand(), item, idxName);
		if (source == null) {
			return null;
		}
		return new JoinMatch(null, loop, delim, source, sbIndex + 2);
	}

	private static boolean isAssignFalse(Statement stmt, String varName) {
		return stmt instanceof ExpressionStatement es
				&& es.getExpression() instanceof Assignment assign
				&& assign.getOperator() == Assignment.Operator.ASSIGN
				&& isNamed(assign.getLeftHandSide(), varName)
				&& assign.getRightHandSide() instanceof BooleanLiteral lit && !lit.booleanValue();
	}

	private static boolean isUnitIncrement(Expression expr, String varName) {
		return (expr instanceof PostfixExpression post
				&& post.getOperator() == PostfixExpression.Operator.INCREMENT
				&& isNamed(post.getOperand(), varName))
				|| (expr instanceof PrefixExpression pre
						&& pre.getOperator() == PrefixExpression.Operator.INCREMENT
						&& isNamed(pre.getOperand(), varName));
	}

	private static boolean isPositiveIndexCheck(Expression cond, String idxName) {
		Expression c = unwrap(cond);
		return c instanceof InfixExpression inf
				&& (inf.getOperator() == Operator.GREATER || inf.getOperator() == Operator.NOT_EQUALS)
				&& isNamed(inf.getLeftOperand(), idxName) && isNumber(inf.getRightOperand(), "0");
	}

	private static Expression matchIndexedSource(Expression boundExpr, Expression itemExpr, String idxName) {
		if (boundExpr instanceof QualifiedName qn && "length".equals(qn.getName().getIdentifier())
				&& itemExpr instanceof ArrayAccess aa
				&& sameExpr(qn.getQualifier(), aa.getArray()) && isNamed(aa.getIndex(), idxName)) {
			return qn.getQualifier();
		}
		MethodInvocation sizeCall = asCall(boundExpr, "size", 0);
		MethodInvocation getCall = asCall(itemExpr, "get", 1);
		if (sizeCall != null && sizeCall.getExpression() != null && getCall != null && getCall.getExpression() != null
				&& sameExpr(sizeCall.getExpression(), getCall.getExpression())
				&& isNamed((ASTNode) getCall.arguments().get(0), idxName)) {
			return sizeCall.getExpression();
		}
		return null;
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
						for (int i = 0; i < stmts.size(); i++) {
							VariableDeclarationFragment frag = singleFragment(stmts.get(i));
							if (frag == null || frag.getInitializer() == null || frag.getInitializer() instanceof NullLiteral) {
								continue;
							}
							VariableDeclarationStatement decl = (VariableDeclarationStatement) stmts.get(i);
							if (!hasQualifiedName(decl.getType().resolveBinding(), "java.lang.String")) {
								continue;
							}
							IVariableBinding varBinding = frag.resolveBinding();
							String varName = frag.getName().getIdentifier();
							List<Assignment> appends = new ArrayList<>();
							int j = i + 1;
							while (j < stmts.size() && stmts.get(j) instanceof ExpressionStatement es
									&& es.getExpression() instanceof Assignment assign
									&& assign.getOperator() == Assignment.Operator.PLUS_ASSIGN
									&& assign.getLeftHandSide() instanceof SimpleName lhs
									&& varBinding.isEqualTo(lhs.resolveBinding())) {
								appends.add(assign);
								j++;
							}
							if (appends.size() < 2
									|| appends.stream().anyMatch(a -> referencesVar(a.getRightHandSide(), varName, varBinding))) {
								continue;
							}
							List<SimpleName> tailReads = collectSafeTailReads(stmts, j, varName, varBinding);
							if (tailReads.isEmpty()) {
								continue;
							}
							ctx.rewrite.replace(decl.getType(), ctx.ast.newSimpleType(ctx.ast.newSimpleName("StringBuilder")), null);
							ctx.rewrite.replace(frag.getInitializer(), newStringBuilderInit(ctx, frag.getInitializer()), null);
							for (Assignment append : appends) {
								ctx.rewrite.replace(append,
										newCall(ctx.ast, ctx.ast.newSimpleName(varName), "append", ctx.copy(append.getRightHandSide())),
										null);
							}
							for (SimpleName read : tailReads) {
								ctx.rewrite.replace(read, newCall(ctx.ast, ctx.ast.newSimpleName(varName), "toString"), null);
							}
						}
					}
				}));
	}

	private static boolean referencesVar(Expression expr, String varName, IVariableBinding varBinding) {
		for (SimpleName name : findNames(expr, varName)) {
			IBinding resolved = name.resolveBinding();
			if (varBinding.isEqualTo(resolved) || (resolved == null && !isMemberName(name))) {
				return true;
			}
		}
		return false;
	}

	private static List<SimpleName> collectSafeTailReads(
			List<Statement> stmts, int fromIndex, String varName, IVariableBinding varBinding) {
		List<SimpleName> reads = new ArrayList<>();
		for (int k = fromIndex; k < stmts.size(); k++) {
			for (SimpleName name : findNames(stmts.get(k), varName)) {
				IBinding resolved = name.resolveBinding();
				if (varBinding.isEqualTo(resolved)) {
					if (isAssignmentTarget(name)) {
						return List.of();
					}
					reads.add(name);
				} else if (resolved == null && !isMemberName(name)) {
					return List.of();
				}
			}
		}
		return reads;
	}

	private static boolean isMemberName(SimpleName name) {
		ASTNode parent = name.getParent();
		return (parent instanceof FieldAccess fa && fa.getName() == name)
				|| (parent instanceof QualifiedName qn && qn.getName() == name)
				|| (parent instanceof MethodInvocation mi && mi.getName() == name);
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
