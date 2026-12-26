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

import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.containsPattern;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.endsWithTransfer;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.isStrictlyPassive;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.negate;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.rewriteCleanUp;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.sameExpr;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.singleFragment;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.unwrap;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.wrapInParens;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.BREAK_LOOP;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONTROLFLOW_MERGE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.CONTROL_STATEMENTS_CONVERT_TO_SWITCH_EXPRESSIONS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.EXTRACT_INCREMENT;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.MERGE_CONDITIONAL_BLOCKS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PULL_OUT_IF_FROM_IF_ELSE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PULL_UP_ASSIGNMENT;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.RAISE_EMBEDDED_IF;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REDUCE_INDENTATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REMOVE_USELESS_CONTINUE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REMOVE_USELESS_RETURN;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.RETURN_EXPRESSION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.UNLOOPED_WHILE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.UNREACHABLE_BLOCK;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.ArrayInitializer;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.BooleanLiteral;
import org.eclipse.jdt.core.dom.BreakStatement;
import org.eclipse.jdt.core.dom.CharacterLiteral;
import org.eclipse.jdt.core.dom.Comment;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ContinueStatement;
import org.eclipse.jdt.core.dom.DoStatement;
import org.eclipse.jdt.core.dom.EnhancedForStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.IBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.InfixExpression.Operator;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.NullLiteral;
import org.eclipse.jdt.core.dom.NumberLiteral;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.Pattern;
import org.eclipse.jdt.core.dom.PostfixExpression;
import org.eclipse.jdt.core.dom.PrefixExpression;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.Statement;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.SwitchCase;
import org.eclipse.jdt.core.dom.SwitchStatement;
import org.eclipse.jdt.core.dom.ThrowStatement;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.WhileStatement;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jdt.ui.cleanup.ICleanUp;

/**
 * Headless implementations of Eclipse's control-flow cleanups: useless return, useless continue,
 * unlooped while, unreachable block, reduce indentation, merge conditional blocks, and pull-up
 * assignment.
 */
final class ControlFlowCleanUps {

	private ControlFlowCleanUps() {}

	@SuppressWarnings("unchecked")
	static ICleanUp uselessReturn() {
		return rewriteCleanUp("Remove useless return", REMOVE_USELESS_RETURN, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block node) {
				List<Statement> stmts = node.statements();
				ASTNode parent = node.getParent();
				if (!stmts.isEmpty()
						&& (parent instanceof MethodDeclaration || parent instanceof LambdaExpression)
						&& stmts.get(stmts.size() - 1) instanceof ReturnStatement ret && ret.getExpression() == null) {
					ctx.rewrite.remove(ret, null);
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp uselessContinue() {
		return rewriteCleanUp("Remove useless continue", REMOVE_USELESS_CONTINUE, (ast, ctx) -> ast.accept(new ASTVisitor() {
			private void checkLoopBody(Statement body) {
				if (body instanceof Block block) {
					List<Statement> stmts = block.statements();
					if (!stmts.isEmpty() && stmts.get(stmts.size() - 1) instanceof ContinueStatement cont
							&& cont.getLabel() == null) {
						ctx.rewrite.remove(cont, null);
					}
				}
			}

			@Override
			public void endVisit(ForStatement node) {
				checkLoopBody(node.getBody());
			}

			@Override
			public void endVisit(EnhancedForStatement node) {
				checkLoopBody(node.getBody());
			}

			@Override
			public void endVisit(WhileStatement node) {
				checkLoopBody(node.getBody());
			}

			@Override
			public void endVisit(DoStatement node) {
				checkLoopBody(node.getBody());
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp unloopedWhile() {
		return rewriteCleanUp("Convert unlooped while to if", UNLOOPED_WHILE, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(WhileStatement node) {
				if (!(node.getBody() instanceof Block block)) {
					return;
				}
				List<Statement> stmts = block.statements();
				if (stmts.isEmpty() || !(stmts.get(stmts.size() - 1) instanceof BreakStatement lastBreak)
						|| lastBreak.getLabel() != null || hasOtherLoopJump(block, lastBreak)) {
					return;
				}
				Block newBody = ctx.ast.newBlock();
				for (int i = 0; i < stmts.size() - 1; i++) {
					newBody.statements().add(ctx.copy(stmts.get(i)));
				}
				IfStatement replacement = ctx.ast.newIfStatement();
				replacement.setExpression(ctx.copy(node.getExpression()));
				replacement.setThenStatement(newBody);
				ctx.rewrite.replace(node, replacement, null);
			}
		}));
	}

	private static boolean hasOtherLoopJump(Block body, BreakStatement ignoredLastBreak) {
		boolean[] found = {false};
		int[] depth = {0};
		body.accept(new ASTVisitor() {
			@Override
			public void endVisit(BreakStatement node) {
				if (node != ignoredLastBreak && (depth[0] == 0 || node.getLabel() != null)) {
					found[0] = true;
				}
			}

			@Override
			public void endVisit(ContinueStatement node) {
				if (depth[0] == 0 || node.getLabel() != null) {
					found[0] = true;
				}
			}

			@Override
			public void preVisit(ASTNode node) {
				if (isNestedJumpTarget(node)) {
					depth[0]++;
				}
			}

			@Override
			public void postVisit(ASTNode node) {
				if (isNestedJumpTarget(node)) {
					depth[0]--;
				}
			}
		});
		return found[0];
	}

	private static final Set<Integer> NESTED_JUMP_TARGETS = Set.of(
			ASTNode.FOR_STATEMENT, ASTNode.ENHANCED_FOR_STATEMENT,
			ASTNode.WHILE_STATEMENT, ASTNode.DO_STATEMENT, ASTNode.SWITCH_STATEMENT);

	private static boolean isNestedJumpTarget(ASTNode node) {
		return NESTED_JUMP_TARGETS.contains(node.getNodeType());
	}

	static ICleanUp unreachableBlock() {
		return rewriteCleanUp("Remove unreachable block", UNREACHABLE_BLOCK, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(IfStatement node) {
				if (!(unwrap(node.getExpression()) instanceof BooleanLiteral literal)) {
					return;
				}
				if (literal.booleanValue()) {
					ctx.rewrite.replace(node, ctx.copy(node.getThenStatement()), null);
					return;
				}
				if (node.getElseStatement() != null) {
					ctx.rewrite.replace(node, ctx.copy(node.getElseStatement()), null);
					return;
				}
				if (node.getParent() instanceof Block) {
					ctx.rewrite.remove(node, null);
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp reduceIndentation() {
		return rewriteCleanUp("Reduce indentation", REDUCE_INDENTATION, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(IfStatement node) {
				Statement elseStmt = node.getElseStatement();
				if (elseStmt == null || !(node.getParent() instanceof Block parentBlock)
						|| !endsWithTransfer(node.getThenStatement())) {
					return;
				}
				List<Statement> elseStmts = elseStmt instanceof Block block ? block.statements() : List.of(elseStmt);
				if (hasNameCollision(elseStmts, parentBlock, node)) {
					return;
				}
				ctx.rewrite.remove(elseStmt, null);
				ListRewrite listRewrite = ctx.rewrite.getListRewrite(parentBlock, Block.STATEMENTS_PROPERTY);
				ASTNode anchor = node;
				for (Statement stmt : elseStmts) {
					Statement copy = ctx.copy(stmt);
					listRewrite.insertAfter(copy, anchor, null);
					anchor = copy;
				}
			}
		}));
	}

	@SuppressWarnings("unchecked")
	private static boolean hasNameCollision(List<Statement> elseStmts, Block parentBlock, IfStatement ifStmt) {
		Set<String> declared = new HashSet<>();
		for (Statement stmt : elseStmts) {
			if (stmt instanceof VariableDeclarationStatement decl) {
				for (VariableDeclarationFragment frag : (List<VariableDeclarationFragment>) decl.fragments()) {
					declared.add(frag.getName().getIdentifier());
				}
			}
		}
		List<Statement> siblings = parentBlock.statements();
		for (int i = siblings.indexOf(ifStmt) + 1; i < siblings.size(); i++) {
			for (String name : declared) {
				if (!AstCleanUpSupport.findNames(siblings.get(i), name).isEmpty()) {
					return true;
				}
			}
		}
		return false;
	}

	static ICleanUp mergeConditionalBlocks() {
		return rewriteCleanUp("Merge conditional blocks", MERGE_CONDITIONAL_BLOCKS, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public boolean visit(IfStatement node) {
				if (!(node.getElseStatement() instanceof IfStatement nextIf)
						|| containsPattern(node.getExpression()) || containsPattern(nextIf.getExpression())
						|| !node.getThenStatement().subtreeMatch(new ASTMatcher(), nextIf.getThenStatement())) {
					return true;
				}
				InfixExpression combined = ctx.ast.newInfixExpression();
				combined.setOperator(InfixExpression.Operator.CONDITIONAL_OR);
				combined.setLeftOperand(wrapForOr(ctx, node.getExpression()));
				combined.setRightOperand(wrapForOr(ctx, nextIf.getExpression()));
				ctx.rewrite.replace(node.getExpression(), combined, null);
				if (nextIf.getElseStatement() != null) {
					ctx.rewrite.replace(nextIf, ctx.copy(nextIf.getElseStatement()), null);
				} else {
					ctx.rewrite.remove(nextIf, null);
				}
				return false;
			}
		}));
	}

	private static final Set<Integer> WRAP_FOR_OR_TYPES = Set.of(
			ASTNode.CONDITIONAL_EXPRESSION, ASTNode.ASSIGNMENT);

	private static final Set<InfixExpression.Operator> WRAP_INFIX_FOR_OR = Set.of(
			InfixExpression.Operator.CONDITIONAL_AND,
			InfixExpression.Operator.AND,
			InfixExpression.Operator.OR,
			InfixExpression.Operator.XOR);

	private static Expression wrapForOr(AstCleanUpSupport.RewriteContext ctx, Expression expr) {
		Expression copy = ctx.copy(expr);
		boolean needsParens = WRAP_FOR_OR_TYPES.contains(expr.getNodeType())
				|| (expr instanceof InfixExpression infix && WRAP_INFIX_FOR_OR.contains(infix.getOperator()));
		return needsParens ? wrapInParens(ctx.ast, copy) : copy;
	}

	static ICleanUp pullUpAssignment() {
		return rewriteCleanUp("Pull up assignment", PULL_UP_ASSIGNMENT, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(IfStatement node) {
				if (!(node.getParent() instanceof Block parentBlock)) {
					return;
				}
				Assignment assignment = leadingAssignment(node.getExpression());
				if (assignment == null || assignment.getOperator() != Assignment.Operator.ASSIGN
						|| !(assignment.getLeftHandSide() instanceof SimpleName lhs)
						|| !(lhs.resolveBinding() instanceof IVariableBinding binding)
						|| binding.isField()) {
					return;
				}
				ExpressionStatement pulled = ctx.ast.newExpressionStatement(ctx.copy(assignment));
				ctx.rewrite.getListRewrite(parentBlock, Block.STATEMENTS_PROPERTY).insertBefore(pulled, node, null);
				ASTNode toReplace = assignment.getParent() instanceof ParenthesizedExpression parens ? parens : assignment;
				ctx.rewrite.replace(toReplace, ctx.copy(lhs), null);
			}
		}));
	}

	private static Assignment leadingAssignment(Expression expr) {
		Expression inner = unwrap(expr);
		if (inner instanceof Assignment assignment) {
			return assignment;
		}
		if (inner instanceof InfixExpression infix && unwrap(infix.getLeftOperand()) instanceof Assignment leftAssign) {
			return leftAssign;
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	static ICleanUp returnExpression() {
		return rewriteCleanUp("Inline returned local variable", RETURN_EXPRESSION, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public void endVisit(Block block) {
				List<Statement> stmts = block.statements();
				for (int i = 0; i + 1 < stmts.size(); i++) {
					if (!(stmts.get(i) instanceof VariableDeclarationStatement decl)
							|| !(stmts.get(i + 1) instanceof ReturnStatement ret)
							|| !(ret.getExpression() instanceof SimpleName retName)) {
						continue;
					}
					VariableDeclarationFragment frag = singleFragment(decl);
					if (frag == null || frag.getInitializer() == null
							|| frag.getInitializer() instanceof ArrayInitializer
							|| hasAnnotation(decl.modifiers())
							|| !frag.getName().getIdentifier().equals(retName.getIdentifier())) {
						continue;
					}
					if (!sameReturnType(decl.getType().resolveBinding(), enclosingReturnType(ret))) {
						continue;
					}
					ctx.rewrite.remove(decl, null);
					ctx.rewrite.replace(retName, ctx.copy(frag.getInitializer()), null);
				}
			}
		}));
	}

	private static boolean hasAnnotation(List<?> modifiers) {
		for (Object mod : modifiers) {
			if (mod instanceof Annotation) {
				return true;
			}
		}
		return false;
	}

	private static ITypeBinding enclosingReturnType(ASTNode node) {
		ASTNode cur = node.getParent();
		while (!(cur instanceof MethodDeclaration md)) {
			if (cur instanceof LambdaExpression) {
				return null;
			}
			cur = cur.getParent();
		}
		return md.getReturnType2().resolveBinding();
	}

	private static boolean sameReturnType(ITypeBinding localType, ITypeBinding returnType) {
		return localType != null && localType.isEqualTo(returnType);
	}

	private static final Set<Operator> WRAP_INFIX_FOR_AND = Set.of(
			Operator.CONDITIONAL_OR, Operator.OR, Operator.XOR, Operator.AND);

	@SuppressWarnings("unchecked")
	static ICleanUp embeddedIf() {
		return rewriteCleanUp("Raise embedded if into parent if", RAISE_EMBEDDED_IF, (ast, ctx) -> ast.accept(new ASTVisitor() {
			@Override
			public boolean visit(IfStatement outer) {
				if (outer.getElseStatement() != null) {
					return true;
				}
				Statement innerStmt = soleStatement(outer.getThenStatement());
				if (!(innerStmt instanceof IfStatement inner) || inner.getElseStatement() != null) {
					return true;
				}
				if (hasOuterBlockComments(ast, outer.getThenStatement(), inner)) {
					return true;
				}
				InfixExpression combined = ctx.ast.newInfixExpression();
				combined.setOperator(Operator.CONDITIONAL_AND);
				combined.setLeftOperand(wrapForAnd(ctx, outer.getExpression()));
				combined.setRightOperand(wrapForAnd(ctx, inner.getExpression()));
				ctx.rewrite.replace(outer.getExpression(), combined, null);
				ctx.rewrite.replace(outer.getThenStatement(), ctx.rewrite.createMoveTarget(inner.getThenStatement()), null);
				return false;
			}
		}));
	}

	@SuppressWarnings("unchecked")
	private static boolean hasOuterBlockComments(CompilationUnit unit, Statement outerThen, IfStatement inner) {
		if (!(outerThen instanceof Block block)) {
			return false;
		}
		int blockStart = block.getStartPosition();
		int blockEnd = blockStart + block.getLength();
		int innerStart = inner.getStartPosition();
		int innerEnd = innerStart + inner.getLength();
		for (Comment comment : (List<Comment>) unit.getCommentList()) {
			int pos = comment.getStartPosition();
			if ((pos > blockStart && pos < innerStart) || (pos >= innerEnd && pos < blockEnd)) {
				return true;
			}
		}
		return false;
	}

	private static Expression wrapForAnd(AstCleanUpSupport.RewriteContext ctx, Expression expr) {
		Expression copy = ctx.copy(expr);
		boolean needsParens = WRAP_FOR_OR_TYPES.contains(expr.getNodeType())
				|| (expr instanceof InfixExpression infix && WRAP_INFIX_FOR_AND.contains(infix.getOperator()));
		return needsParens ? wrapInParens(ctx.ast, copy) : copy;
	}

	@SuppressWarnings("unchecked")
	private static Statement soleStatement(Statement stmt) {
		if (stmt instanceof Block block) {
			List<Statement> stmts = block.statements();
			return stmts.size() == 1 ? stmts.get(0) : null;
		}
		return stmt;
	}

	@SuppressWarnings("unchecked")
	static ICleanUp extractIncrement() {
		return rewriteCleanUp("Extract increment/decrement from expression", EXTRACT_INCREMENT,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(Block block) {
						List<Statement> stmts = block.statements();
						ListRewrite listRewrite = ctx.rewrite.getListRewrite(block, Block.STATEMENTS_PROPERTY);
						for (Statement stmt : stmts) {
							Expression inc = findSafeExtractableIncrement(stmt);
							if (inc == null) {
								continue;
							}
							boolean prefix = inc instanceof PrefixExpression;
							SimpleName operand = (SimpleName) (prefix
									? ((PrefixExpression) inc).getOperand()
									: ((PostfixExpression) inc).getOperand());
							boolean isInc = prefix
									? ((PrefixExpression) inc).getOperator() == PrefixExpression.Operator.INCREMENT
									: ((PostfixExpression) inc).getOperator() == PostfixExpression.Operator.INCREMENT;
							PostfixExpression standalone = ctx.ast.newPostfixExpression();
							standalone.setOperand(ctx.copy(operand));
							standalone.setOperator(isInc
									? PostfixExpression.Operator.INCREMENT
									: PostfixExpression.Operator.DECREMENT);
							ExpressionStatement extracted = ctx.ast.newExpressionStatement(standalone);
							ctx.rewrite.replace(inc, ctx.copy(operand), null);
							if (prefix) {
								listRewrite.insertBefore(extracted, stmt, null);
							} else {
								listRewrite.insertAfter(extracted, stmt, null);
							}
						}
					}
				}));
	}

	private static Expression findSafeExtractableIncrement(Statement stmt) {
		List<Expression> candidates = new ArrayList<>();
		stmt.accept(new ASTVisitor() {
			@Override
			public void endVisit(PostfixExpression node) {
				candidates.add(node);
			}

			@Override
			public void endVisit(PrefixExpression node) {
				PrefixExpression.Operator op = node.getOperator();
				if (op == PrefixExpression.Operator.INCREMENT || op == PrefixExpression.Operator.DECREMENT) {
					candidates.add(node);
				}
			}
		});
		if (candidates.size() != 1) {
			return null;
		}
		Expression inc = candidates.get(0);
		Expression rawOperand = inc instanceof PrefixExpression pe ? pe.getOperand() : ((PostfixExpression) inc).getOperand();
		if (!(rawOperand instanceof SimpleName varName)
				|| !(varName.resolveBinding() instanceof IVariableBinding binding)
				|| binding.isField()
				|| isInConditionalBranch(inc, stmt)
				|| countBindingOccurrences(stmt, binding) != 1
				|| !isNonThrowingStatement(stmt, inc)) {
			return null;
		}
		return inc;
	}

	private static boolean isInConditionalBranch(Expression inc, Statement stmt) {
		for (ASTNode cur = inc; cur != stmt; cur = cur.getParent()) {
			ASTNode parent = cur.getParent();
			if (parent instanceof InfixExpression inf
					&& (inf.getOperator() == Operator.CONDITIONAL_AND || inf.getOperator() == Operator.CONDITIONAL_OR)
					&& cur != inf.getLeftOperand()) {
				return true;
			}
		}
		return false;
	}

	private static int countBindingOccurrences(ASTNode scope, IVariableBinding target) {
		int[] count = {0};
		scope.accept(new ASTVisitor() {
			@Override
			public void endVisit(SimpleName node) {
				if (target.isEqualTo(node.resolveBinding())) {
					count[0]++;
				}
			}
		});
		return count[0];
	}

	private static boolean isNonThrowingStatement(Statement stmt, Expression ignoredInc) {
		if (stmt instanceof VariableDeclarationStatement decl) {
			VariableDeclarationFragment frag = singleFragment(decl);
			return frag != null && isNonThrowingExpr(frag.getInitializer(), ignoredInc);
		}
		if (stmt instanceof ExpressionStatement es && es.getExpression() instanceof Assignment assign) {
			return assign.getLeftHandSide() instanceof SimpleName
					&& isNonThrowingExpr(assign.getRightHandSide(), ignoredInc);
		}
		return false;
	}

	private static boolean isNonThrowingExpr(Expression expr, Expression ignoredInc) {
		Expression e = unwrap(expr);
		if (e == ignoredInc) {
			return true;
		}
		if (e instanceof InfixExpression inf
				&& inf.getOperator() != Operator.DIVIDE && inf.getOperator() != Operator.REMAINDER) {
			if (!isNonThrowingExpr(inf.getLeftOperand(), ignoredInc)
					|| !isNonThrowingExpr(inf.getRightOperand(), ignoredInc)) {
				return false;
			}
			for (Object ext : inf.extendedOperands()) {
				if (!isNonThrowingExpr((Expression) ext, ignoredInc)) {
					return false;
				}
			}
			return true;
		}
		if (e instanceof PrefixExpression pre) {
			return isNonThrowingExpr(pre.getOperand(), ignoredInc);
		}
		return isStrictlyPassive(e);
	}

	@SuppressWarnings("unchecked")
	static ICleanUp controlFlowMerge() {
		return rewriteCleanUp("Pull out common trailing statements from if/else", CONTROLFLOW_MERGE,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public boolean visit(IfStatement node) {
						if (!(node.getParent() instanceof Block parentBlock) || node.getElseStatement() == null) {
							return true;
						}
						List<Statement> thenStmts = branchStatements(node.getThenStatement());
						List<Statement> elseStmts = branchStatements(node.getElseStatement());
						int commonCount = countCommonTrailing(thenStmts, elseStmts);
						if (commonCount == 0) {
							return true;
						}
						List<Statement> tail = thenStmts.subList(thenStmts.size() - commonCount, thenStmts.size());
						if (referencesLocalDeclaredIn(tail, thenStmts.subList(0, thenStmts.size() - commonCount))
								|| referencesLocalDeclaredIn(tail, elseStmts.subList(0, elseStmts.size() - commonCount))) {
							return true;
						}
						boolean thenEmpty = commonCount == thenStmts.size();
						boolean elseEmpty = commonCount == elseStmts.size();
						if (thenEmpty && elseEmpty && !isStrictlyPassive(node.getExpression())) {
							return true;
						}
						ListRewrite parentRewrite = ctx.rewrite.getListRewrite(parentBlock, Block.STATEMENTS_PROPERTY);
						ASTNode anchor = node;
						for (Statement common : tail) {
							Statement moved = (Statement) ctx.rewrite.createMoveTarget(common);
							parentRewrite.insertAfter(moved, anchor, null);
							anchor = moved;
						}
						if (thenEmpty && elseEmpty) {
							ctx.rewrite.remove(node, null);
						} else if (thenEmpty) {
							ctx.rewrite.replace(node.getExpression(), negate(ctx, node.getExpression()), null);
							removeTrailing(ctx, elseStmts, commonCount);
							ctx.rewrite.replace(node.getThenStatement(), ctx.rewrite.createMoveTarget(node.getElseStatement()), null);
						} else if (elseEmpty) {
							ctx.rewrite.remove(node.getElseStatement(), null);
						} else {
							removeTrailing(ctx, elseStmts, commonCount);
						}
						return false;
					}
				}));
	}

	@SuppressWarnings("unchecked")
	private static List<Statement> branchStatements(Statement branch) {
		if (branch instanceof Block block) {
			return block.statements();
		}
		if (branch instanceof IfStatement) {
			return List.of();
		}
		return List.of(branch);
	}

	private static int countCommonTrailing(List<Statement> a, List<Statement> b) {
		int count = 0;
		ASTMatcher matcher = new ASTMatcher();
		while (count < a.size() && count < b.size()
				&& a.get(a.size() - 1 - count).subtreeMatch(matcher, b.get(b.size() - 1 - count))) {
			count++;
		}
		return count;
	}

	@SuppressWarnings("unchecked")
	private static boolean referencesLocalDeclaredIn(List<Statement> tail, List<Statement> prefix) {
		Set<String> declared = new HashSet<>();
		for (Statement stmt : prefix) {
			if (stmt instanceof VariableDeclarationStatement decl) {
				for (VariableDeclarationFragment frag : (List<VariableDeclarationFragment>) decl.fragments()) {
					declared.add(frag.getName().getIdentifier());
				}
			}
		}
		for (Statement stmt : tail) {
			for (String name : declared) {
				if (!AstCleanUpSupport.findNames(stmt, name).isEmpty()) {
					return true;
				}
			}
		}
		return false;
	}

	private static void removeTrailing(
			AstCleanUpSupport.RewriteContext ctx, List<Statement> stmts, int count) {
		for (int i = stmts.size() - count; i < stmts.size(); i++) {
			ctx.rewrite.remove(stmts.get(i), null);
		}
	}

	@SuppressWarnings("unchecked")
	static ICleanUp pullOutIfFromIfElse() {
		return rewriteCleanUp("Pull out common inner if from if/else", PULL_OUT_IF_FROM_IF_ELSE,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public boolean visit(IfStatement outer) {
						Statement thenInnerStmt = soleStatement(outer.getThenStatement());
						Statement elseInnerStmt = soleStatement(outer.getElseStatement());
						if (!(thenInnerStmt instanceof IfStatement thenInner)
								|| !(elseInnerStmt instanceof IfStatement elseInner)
								|| thenInner.getElseStatement() != null
								|| elseInner.getElseStatement() != null
								|| !sameExpr(thenInner.getExpression(), elseInner.getExpression())
								|| !isStrictlyPassive(outer.getExpression())
								|| !isStrictlyPassive(thenInner.getExpression())) {
							return true;
						}
						IfStatement innerIf = ctx.ast.newIfStatement();
						innerIf.setExpression(ctx.copy(outer.getExpression()));
						innerIf.setThenStatement((Statement) ctx.rewrite.createMoveTarget(thenInner.getThenStatement()));
						innerIf.setElseStatement((Statement) ctx.rewrite.createMoveTarget(elseInner.getThenStatement()));
						Block outerBody = ctx.ast.newBlock();
						outerBody.statements().add(innerIf);
						IfStatement replacement = ctx.ast.newIfStatement();
						replacement.setExpression(ctx.copy(thenInner.getExpression()));
						replacement.setThenStatement(outerBody);
						ctx.rewrite.replace(outer, replacement, null);
						return false;
					}
				}));
	}

	@SuppressWarnings("unchecked")
	static ICleanUp breakLoop() {
		return rewriteCleanUp("Add break to loop after constant assignment", BREAK_LOOP,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(EnhancedForStatement loop) {
						ITypeBinding exprType = loop.getExpression().resolveTypeBinding();
						ITypeBinding paramType = loop.getParameter().getType().resolveBinding();
						if (exprType == null || !exprType.isArray()
								|| !exprType.getElementType().isEqualTo(paramType)) {
							return;
						}
						tryInsertBreak(loop, loop.getBody(), ctx);
					}

					@Override
					public void endVisit(ForStatement loop) {
						if (loop.getExpression() != null && !isStrictlyPassive(loop.getExpression())) {
							return;
						}
						tryInsertBreak(loop, loop.getBody(), ctx);
					}
				}));
	}

	@SuppressWarnings("unchecked")
	private static void tryInsertBreak(Statement loop, Statement body, AstCleanUpSupport.RewriteContext ctx) {
		Statement sole = soleStatement(body);
		if (!(sole instanceof IfStatement guard) || guard.getElseStatement() != null
				|| !isStrictlyPassive(guard.getExpression())) {
			return;
		}
		Statement assignStmt = soleStatement(guard.getThenStatement());
		if (!(assignStmt instanceof ExpressionStatement es)
				|| !(es.getExpression() instanceof Assignment assign)
				|| assign.getOperator() != Assignment.Operator.ASSIGN
				|| !(assign.getLeftHandSide() instanceof SimpleName target)
				|| !isCompileTimeLiteral(assign.getRightHandSide())) {
			return;
		}
		IBinding targetBinding = target.resolveBinding();
		if (!(targetBinding instanceof IVariableBinding vb) || countBindingOccurrences(loop, vb) != 1) {
			return;
		}
		BreakStatement brk = ctx.ast.newBreakStatement();
		Block replacement = ctx.ast.newBlock();
		replacement.statements().add(ctx.copy(assignStmt));
		replacement.statements().add(brk);
		ctx.rewrite.replace(guard.getThenStatement(), replacement, null);
	}

	private static boolean isCompileTimeLiteral(Expression expr) {
		Expression e = unwrap(expr);
		return e instanceof BooleanLiteral || e instanceof NumberLiteral
				|| e instanceof CharacterLiteral || e instanceof StringLiteral || e instanceof NullLiteral;
	}

	private record SwitchGroup(List<SwitchCase> labels, List<Statement> body) {}

	static ICleanUp switchArrowRules() {
		return rewriteCleanUp("Convert switch statements to arrow rules",
				CONTROL_STATEMENTS_CONVERT_TO_SWITCH_EXPRESSIONS,
				(ast, ctx) -> ast.accept(new ASTVisitor() {
					@Override
					public void endVisit(SwitchStatement node) {
						convertStatementSwitchToArrowRules(node, ctx);
					}
				}));
	}

	@SuppressWarnings("unchecked")
	private static void convertStatementSwitchToArrowRules(SwitchStatement node, AstCleanUpSupport.RewriteContext ctx) {
		List<Statement> stmts = node.statements();
		if (stmts.isEmpty()) {
			return;
		}
		List<SwitchGroup> groups = new ArrayList<>();
		int i = 0;
		while (i < stmts.size()) {
			List<SwitchCase> labels = new ArrayList<>();
			while (i < stmts.size() && stmts.get(i) instanceof SwitchCase sc) {
				if (sc.isSwitchLabeledRule()) {
					return;
				}
				labels.add(sc);
				i++;
			}
			List<Statement> body = new ArrayList<>();
			while (i < stmts.size() && !(stmts.get(i) instanceof SwitchCase)) {
				body.add(stmts.get(i));
				i++;
			}
			groups.add(new SwitchGroup(labels, body));
		}
		for (int g = 0; g < groups.size(); g++) {
			SwitchGroup group = groups.get(g);
			if (!canFormArrowLabel(group.labels)) {
				return;
			}
			if (g + 1 < groups.size() && !endsWithTransfer(group.body.get(group.body.size() - 1))) {
				return;
			}
			for (int later = g + 1; later < groups.size(); later++) {
				if (referencesLocalDeclaredIn(groups.get(later).body, group.body)) {
					return;
				}
			}
		}
		SwitchStatement replacement = ctx.ast.newSwitchStatement();
		replacement.setExpression(ctx.copy(node.getExpression()));
		for (SwitchGroup group : groups) {
			replacement.statements().add(buildArrowSwitchCase(ctx, group.labels));
			replacement.statements().add(buildArrowRuleBody(ctx, group.body));
		}
		ctx.rewrite.replace(node, replacement, null);
	}

	@SuppressWarnings("unchecked")
	private static boolean canFormArrowLabel(List<SwitchCase> labels) {
		boolean hasDefault = false;
		boolean hasNull = false;
		boolean hasNonNullExpr = false;
		for (SwitchCase sc : labels) {
			if (sc.isDefault()) {
				hasDefault = true;
			}
			for (Expression expr : (List<Expression>) sc.expressions()) {
				if (expr instanceof Pattern) {
					return false;
				}
				if (expr instanceof NullLiteral) {
					hasNull = true;
				} else {
					hasNonNullExpr = true;
				}
			}
		}
		return !((hasDefault || hasNull) && hasNonNullExpr);
	}

	@SuppressWarnings("unchecked")
	private static SwitchCase buildArrowSwitchCase(AstCleanUpSupport.RewriteContext ctx, List<SwitchCase> labels) {
		SwitchCase rule = ctx.ast.newSwitchCase();
		rule.setSwitchLabeledRule(true);
		boolean hasDefault = false;
		boolean hasNull = false;
		List<Expression> exprs = new ArrayList<>();
		for (SwitchCase sc : labels) {
			if (sc.isDefault()) {
				hasDefault = true;
			}
			for (Expression expr : (List<Expression>) sc.expressions()) {
				if (expr instanceof NullLiteral) {
					hasNull = true;
				} else {
					exprs.add(expr);
				}
			}
		}
		if (hasNull) {
			rule.expressions().add(ctx.ast.newNullLiteral());
			if (hasDefault) {
				rule.expressions().add(ctx.ast.newCaseDefaultExpression());
			}
		} else {
			for (Expression expr : exprs) {
				rule.expressions().add(ctx.copy(expr));
			}
		}
		return rule;
	}

	@SuppressWarnings("unchecked")
	private static Statement buildArrowRuleBody(AstCleanUpSupport.RewriteContext ctx, List<Statement> body) {
		int end = body.size();
		if (end > 0 && body.get(end - 1) instanceof BreakStatement brk && brk.getLabel() == null) {
			end--;
		}
		if (end == 1) {
			Statement only = body.get(0);
			if (only instanceof ExpressionStatement || only instanceof ThrowStatement || only instanceof Block) {
				return ctx.copy(only);
			}
		}
		Block block = ctx.ast.newBlock();
		for (int i = 0; i < end; i++) {
			block.statements().add(ctx.copy(body.get(i)));
		}
		return block;
	}
}
