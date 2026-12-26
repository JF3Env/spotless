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

import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.endsWithTransfer;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.rewriteCleanUp;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.unwrap;
import static com.diffplug.spotless.extra.glue.jdt.cleanup.AstCleanUpSupport.wrapInParens;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.MERGE_CONDITIONAL_BLOCKS;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.PULL_UP_ASSIGNMENT;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REDUCE_INDENTATION;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REMOVE_USELESS_CONTINUE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.REMOVE_USELESS_RETURN;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.UNLOOPED_WHILE;
import static org.eclipse.jdt.internal.corext.fix.CleanUpConstants.UNREACHABLE_BLOCK;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.BooleanLiteral;
import org.eclipse.jdt.core.dom.BreakStatement;
import org.eclipse.jdt.core.dom.ContinueStatement;
import org.eclipse.jdt.core.dom.DoStatement;
import org.eclipse.jdt.core.dom.EnhancedForStatement;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionStatement;
import org.eclipse.jdt.core.dom.ForStatement;
import org.eclipse.jdt.core.dom.IfStatement;
import org.eclipse.jdt.core.dom.InfixExpression;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.Statement;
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

	private static Expression wrapForOr(AstCleanUpSupport.RewriteContext ctx, Expression expr) {
		Expression copy = ctx.copy(expr);
		return WRAP_FOR_OR_TYPES.contains(expr.getNodeType()) ? wrapInParens(ctx.ast, copy) : copy;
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
						|| !(assignment.getLeftHandSide() instanceof SimpleName lhs)) {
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
}
